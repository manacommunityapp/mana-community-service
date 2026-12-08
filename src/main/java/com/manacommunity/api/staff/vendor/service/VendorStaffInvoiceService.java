package com.manacommunity.api.staff.vendor.service;

import com.manacommunity.api.staff.vendor.entity.VendorAttendanceInvoice;
import com.manacommunity.api.staff.vendor.entity.VendorAttendanceInvoiceLine;
import com.manacommunity.api.staff.vendor.entity.VendorStaffContract;
import com.manacommunity.api.staff.vendor.repository.VendorAttendanceInvoiceLineRepository;
import com.manacommunity.api.staff.vendor.repository.VendorAttendanceInvoiceRepository;
import com.manacommunity.api.staff.vendor.repository.VendorStaffContractRepository;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.staff.enums.BillingType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;

@Service
@RequiredArgsConstructor
public class VendorStaffInvoiceService {

    private static final BigDecimal TDS_RATE = new BigDecimal("0.02");

    private final VendorStaffContractRepository contractRepository;
    private final VendorAttendanceInvoiceRepository invoiceRepository;
    private final VendorAttendanceInvoiceLineRepository lineRepository;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Transactional
    public VendorAttendanceInvoice generateInvoice(Long contractId, YearMonth invoiceMonth,
                                                    List<StaffAttendanceSummary> summaries) {
        VendorStaffContract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new IllegalArgumentException("Contract not found: " + contractId));

        if (invoiceRepository.findByContractIdAndInvoiceMonth(contractId, invoiceMonth.toString()).isPresent()) {
            throw new IllegalStateException("Invoice already exists for " + invoiceMonth);
        }

        VendorAttendanceInvoice invoice = new VendorAttendanceInvoice();
        invoice.setContractId(contractId);
        invoice.setVendorId(contract.getVendorId());
        invoice.setCommunityId(contract.getCommunityId());
        invoice.setInvoiceMonth(invoiceMonth.toString());
        invoice.setStatus("DRAFT");
        invoice.setGeneratedAt(LocalDateTime.now());

        BigDecimal totalAmount = BigDecimal.ZERO;
        BigDecimal totalPenalty = BigDecimal.ZERO;
        int totalStaffDays = 0;

        for (StaffAttendanceSummary s : summaries) {
            VendorAttendanceInvoiceLine line = new VendorAttendanceInvoiceLine();
            line.setStaffId(s.staffId());
            line.setStaffName(s.staffName());
            line.setPresentDays(s.presentDays());
            line.setAbsentDays(s.absentDays());

            BigDecimal dailyRate;
            BigDecimal grossAmount;
            BigDecimal penalty = BigDecimal.ZERO;

            if (contract.getBillingType() == BillingType.PER_HEAD_PER_DAY) {
                dailyRate = contract.getDailyRate();
                grossAmount = dailyRate.multiply(BigDecimal.valueOf(s.presentDays()));
                penalty = contract.getPenaltyPerAbsentDay().multiply(BigDecimal.valueOf(s.absentDays()));
            } else {
                int workingDays = invoiceMonth.lengthOfMonth() - 4; // approx Sundays
                dailyRate = contract.getMonthlyRate().divide(BigDecimal.valueOf(workingDays), 4, RoundingMode.HALF_UP);
                grossAmount = contract.getMonthlyRate();
                penalty = contract.getPenaltyPerAbsentDay().multiply(BigDecimal.valueOf(s.absentDays()));
            }

            BigDecimal lineTotal = grossAmount.subtract(penalty);
            line.setDailyRate(dailyRate);
            line.setGrossAmount(grossAmount);
            line.setPenaltyDeduction(penalty);
            line.setLineTotal(lineTotal.max(BigDecimal.ZERO));

            totalAmount = totalAmount.add(grossAmount);
            totalPenalty = totalPenalty.add(penalty);
            totalStaffDays += s.presentDays();

            invoice = invoiceRepository.save(invoice);
            line.setInvoiceId(invoice.getId());
            lineRepository.save(line);
        }

        BigDecimal tds = totalAmount.subtract(totalPenalty).multiply(TDS_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netPayable = totalAmount.subtract(totalPenalty).subtract(tds);

        invoice.setTotalStaffDays(totalStaffDays);
        invoice.setTotalAmount(totalAmount.setScale(2, RoundingMode.HALF_UP));
        invoice.setPenaltyAmount(totalPenalty.setScale(2, RoundingMode.HALF_UP));
        invoice.setTdsAmount(tds);
        invoice.setNetPayable(netPayable.setScale(2, RoundingMode.HALF_UP));
        return invoiceRepository.save(invoice);
    }

    @Transactional
    public void approveInvoice(Long invoiceId, Long approvedBy) {
        invoiceRepository.findById(invoiceId).ifPresent(inv -> {
            inv.setStatus("PENDING_APPROVAL");
            inv.setApprovedAt(LocalDateTime.now());
            inv.setApprovedBy(approvedBy);
            VendorAttendanceInvoice saved = invoiceRepository.save(inv);
            BigDecimal amount = saved.getNetPayable() != null && saved.getNetPayable().compareTo(BigDecimal.ZERO) > 0
                    ? saved.getNetPayable()
                    : saved.getTotalAmount();
            if (eventPublisher != null && saved.getCommunityId() != null
                    && amount != null && amount.compareTo(BigDecimal.ZERO) > 0) {
                eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                        .communityId(saved.getCommunityId())
                        .sourceModule(SourceModule.VENDOR)
                        .sourceDocumentType("VENDOR_STAFF_INVOICE")
                        .sourceDocumentId(saved.getId())
                        .postingType(FinancialPostingCommand.PostingType.EXPENSE_INCURRED)
                        .baseAmount(amount)
                        .entryDate(LocalDate.now())
                        .narration("Vendor staff invoice #" + saved.getId() + " (" + saved.getInvoiceMonth() + ")")
                        .build()));
            }
        });
    }

    public record StaffAttendanceSummary(Long staffId, String staffName, int presentDays, int absentDays) {}
}
