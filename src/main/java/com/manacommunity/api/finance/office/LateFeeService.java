package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;

/**
 * A late fee is raised once for each invoice that stays unpaid past its grace period, as an invoice of its own
 * that the resident pays like any other. The office can waive one that has not been paid.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LateFeeService {

    static final String PREFIX = "LF-";
    private static final Set<String> OPEN = Set.of("UNPAID", "OVERDUE", "PARTIAL");

    private final CommunityBillingSettingsRepository settings;
    private final MaintenanceLateFeeRepository lateFees;
    private final InvoiceRepository invoices;
    private final InvoiceSettlementService settlement;

    @Scheduled(cron = "${app.finance.late-fee-cron:0 15 7 * * *}")
    public void assessAll() {
        for (CommunityBillingSettings s : settings.findByLateFeeTypeNot("NONE")) {
            try {
                assess(s.getCommunityId(), LocalDate.now());
            } catch (RuntimeException e) {
                log.warn("Late fees for community {} could not be assessed", s.getCommunityId(), e);
            }
        }
    }

    /** Raises the late fees that are due today; running it again the same day raises nothing new. */
    @Transactional
    public int assess(Long communityId, LocalDate today) {
        CommunityBillingSettings rule = settings.findById(communityId).orElse(null);
        if (rule == null || "NONE".equals(rule.getLateFeeType())) {
            return 0;
        }
        int raised = 0;
        for (Invoice source : invoices.findByCommunityId(communityId)) {
            if (!isCandidate(source, rule, today) || lateFees.existsBySourceInvoiceId(source.getId())) {
                continue;
            }
            BigDecimal owed = settlement.outstanding(source);
            BigDecimal fee = feeFor(rule, owed);
            if (fee.signum() <= 0) {
                continue;
            }
            Invoice feeInvoice = invoices.save(Invoice.builder()
                    .invoiceNumber(PREFIX + source.getId() + "-" + today.format(DateTimeFormatter.BASIC_ISO_DATE))
                    .resident(source.getResident()).community(source.getCommunity())
                    .taxableAmount(fee).cgst(BigDecimal.ZERO).sgst(BigDecimal.ZERO).totalAmount(fee)
                    .dueDate(today.plusDays(rule.getLateFeeDueDays())).status("UNPAID").build());
            lateFees.save(MaintenanceLateFee.builder()
                    .communityId(communityId).sourceInvoiceId(source.getId()).feeInvoiceId(feeInvoice.getId())
                    .residentId(source.getResident().getId()).amount(fee).assessedOn(today)
                    .status(MaintenanceLateFee.Status.ASSESSED).build());
            raised++;
        }
        return raised;
    }

    static boolean isCandidate(Invoice invoice, CommunityBillingSettings rule, LocalDate today) {
        return invoice.getResident() != null && invoice.getExpense() == null
                && invoice.getStatus() != null && OPEN.contains(invoice.getStatus().toUpperCase())
                && (invoice.getInvoiceNumber() == null || !invoice.getInvoiceNumber().startsWith(PREFIX))
                && invoice.getDueDate() != null
                && today.isAfter(invoice.getDueDate().plusDays(rule.getLateFeeGraceDays()));
    }

    static BigDecimal feeFor(CommunityBillingSettings rule, BigDecimal owed) {
        BigDecimal fee = "PERCENT".equals(rule.getLateFeeType())
                ? owed.multiply(rule.getLateFeeValue()).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP)
                : rule.getLateFeeValue();
        if (rule.getLateFeeCap() != null && fee.compareTo(rule.getLateFeeCap()) > 0) {
            fee = rule.getLateFeeCap();
        }
        return fee.setScale(2, RoundingMode.HALF_UP);
    }

    @Transactional(readOnly = true)
    public List<MaintenanceLateFee> list(AppUser office, LocalDate from, LocalDate to) {
        Long communityId = FinanceOffice.require(office);
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.minusDays(90);
        if (start.isAfter(end) || start.plusDays(731).isBefore(end)) {
            throw new InvalidInputException("Choose a date range of up to two years, start before end.");
        }
        return lateFees.findByCommunityIdAndAssessedOnBetweenOrderByAssessedOnDesc(communityId, start, end);
    }

    /** Cancels a late fee nobody has paid; one that was paid, even in part, has to be refunded instead. */
    @Transactional
    public MaintenanceLateFee waive(AppUser office, Long id, String reason) {
        Long communityId = FinanceOffice.require(office);
        if (reason == null || reason.isBlank()) {
            throw new InvalidInputException("Say why the late fee is waived.");
        }
        MaintenanceLateFee fee = lateFees.findById(id).filter(f -> communityId.equals(f.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("MaintenanceLateFee", id));
        if (fee.getStatus() == MaintenanceLateFee.Status.WAIVED) {
            throw new InvalidInputException("This late fee is already waived.");
        }
        Invoice feeInvoice = invoices.findByIdAndCommunityId(fee.getFeeInvoiceId(), communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", fee.getFeeInvoiceId()));
        if (settlement.paid(feeInvoice.getId()).signum() > 0 || "PAID".equalsIgnoreCase(feeInvoice.getStatus())) {
            throw new InvalidInputException("This late fee has been paid, in whole or part. Refund it instead of waiving it.");
        }
        feeInvoice.setStatus("CANCELLED");
        invoices.save(feeInvoice);
        fee.setStatus(MaintenanceLateFee.Status.WAIVED);
        fee.setWaivedBy(office.getFullName());
        fee.setWaivedAt(LocalDateTime.now());
        fee.setWaiveReason(reason.trim());
        return lateFees.save(fee);
    }
}
