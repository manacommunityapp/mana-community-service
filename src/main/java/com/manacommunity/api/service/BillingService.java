package com.manacommunity.api.service;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Expense;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.repository.ExpenseRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class BillingService {

    private static final Logger log = LoggerFactory.getLogger(BillingService.class);

    private static final BigDecimal GST_RATE = new BigDecimal("0.09");
    private static final int DUE_DAYS = 30;

    private final ExpenseRepository expenseRepository;
    private final InvoiceRepository invoiceRepository;
    private final AppUserRepository appUserRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsMessagePublisher sqsMessagePublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsProperties sqsProperties;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.service.CanonicalBillingHelper canonicalBillingHelper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    public BillingService(ExpenseRepository expenseRepository,
                          InvoiceRepository invoiceRepository,
                          AppUserRepository appUserRepository) {
        this.expenseRepository = expenseRepository;
        this.invoiceRepository = invoiceRepository;
        this.appUserRepository = appUserRepository;
    }

    /**
     * Calculates the GST breakdown for a given taxable amount.
     * Indian GST: 9% CGST + 9% SGST = 18% total.
     */
    public GstBreakdown calculateGst(BigDecimal taxableAmount) {
        BigDecimal cgst = taxableAmount.multiply(GST_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal sgst = taxableAmount.multiply(GST_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = taxableAmount.add(cgst).add(sgst);
        return new GstBreakdown(taxableAmount, cgst, sgst, total);
    }

    /**
     * Enqueues batch invoice + mock PDF generation for all active residents onto
     * {@code mana-report-jobs} after the approving transaction commits, falling back
     * to direct in-process execution when SQS is disabled.
     *
     * @param expenseId the approved expense to bill for
     * @return CompletableFuture with the generated count (0 immediately when offloaded to SQS)
     */
    @Transactional
    public CompletableFuture<Integer> batchGenerateInvoices(Long expenseId) {
        if (sqsMessagePublisher != null && sqsProperties != null) {
            var payload = new com.manacommunity.api.events.sqs.ReportJobSqsHandler.BatchInvoicePayload(expenseId);
            java.util.concurrent.atomic.AtomicInteger fallbackCount = new java.util.concurrent.atomic.AtomicInteger(0);
            sqsMessagePublisher.publishAfterCommit(
                    sqsProperties.getQueues().getReportJobs(),
                    "BATCH_INVOICE_GENERATION",
                    payload,
                    () -> fallbackCount.set(executeBatchGenerateInvoices(expenseId))
            );
            return CompletableFuture.completedFuture(fallbackCount.get());
        }
        return CompletableFuture.completedFuture(executeBatchGenerateInvoices(expenseId));
    }

    /**
     * Executes batch invoice generation in a dedicated transaction. Invoked by
     * {@link com.manacommunity.api.events.sqs.ReportJobSqsHandler} on SQS consumption
     * or directly as the local fallback.
     */
    @Transactional
    public int executeBatchGenerateInvoices(Long expenseId) {
        log.info("Starting batch invoice generation for expense {}", expenseId);

        Expense expense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new IllegalArgumentException("Expense not found: " + expenseId));

        Community community = expense.getCommunity();

        List<AppUser> accounts = appUserRepository.findByCommunityIdAndIsActiveTrue(community.getId());
        // One share per flat: an owner of two flats pays two shares, a family in one flat pays one.
        List<AppUser> residents = canonicalBillingHelper == null ? accounts
                : canonicalBillingHelper.resolveBillableUnits(community.getId(), accounts).stream()
                        .map(com.manacommunity.api.finance.service.CanonicalBillingHelper.BillableUnit::billedTo)
                        .toList();
        if (residents.isEmpty()) {
            log.warn("No active residents found for community {} — skipping invoice generation", community.getId());
            return 0;
        }

        BigDecimal totalExpense = expense.getAmount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal perResidentBase = totalExpense.divide(BigDecimal.valueOf(residents.size()), 2, RoundingMode.DOWN);
        long extraCents = totalExpense.subtract(perResidentBase.multiply(BigDecimal.valueOf(residents.size())))
                .movePointRight(2).longValueExact();

        AtomicInteger sequence = new AtomicInteger(1);
        String datePrefix = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        LocalDate dueDate = LocalDate.now().plusDays(DUE_DAYS);

        int generated = 0;
        for (AppUser resident : residents) {
            BigDecimal perResidentAmount = perResidentBase;
            if (generated < extraCents) {
                perResidentAmount = perResidentAmount.add(new BigDecimal("0.01"));
            }
            GstBreakdown gst = calculateGst(perResidentAmount);

            String invoiceNumber = String.format("INV-%s-%04d", datePrefix, sequence.getAndIncrement());

            Invoice invoice = Invoice.builder()
                    .invoiceNumber(invoiceNumber)
                    .resident(resident)
                    .community(community)
                    .expense(expense)
                    .taxableAmount(gst.taxableAmount())
                    .cgst(gst.cgst())
                    .sgst(gst.sgst())
                    .totalAmount(gst.total())
                    .dueDate(dueDate)
                    .status("UNPAID")
                    .build();

            Invoice saved = invoiceRepository.save(invoice);
            if (eventPublisher != null && saved != null && saved.getId() != null
                    && community != null && community.getId() != null
                    && gst.total() != null && gst.total().signum() > 0) {
                eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                        com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                                .communityId(community.getId())
                                .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.BILLING)
                                .sourceDocumentType("MAINTENANCE_INVOICE_ISSUED")
                                .sourceDocumentId(saved.getId())
                                .postingType(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.RECEIVABLE_INVOICE_ISSUED)
                                .baseAmount(gst.taxableAmount())
                                .taxAmount(gst.cgst().add(gst.sgst()))
                                .entryDate(LocalDate.now())
                                .narration("Expense batch invoice issued: " + invoiceNumber)
                                .build()));
            }
            generated++;

            // PDF generation/storage is not configured in this service; leave the URL empty
            // rather than exposing a fabricated S3 URL that cannot serve a real document.
        }

        log.info("Batch invoice generation complete: {} invoices for expense {} in community {}",
                generated, expenseId, community.getId());

        return generated;
    }

    /**
     * Marks an invoice as paid.
     */
    @Transactional
    public Invoice markAsPaid(Long invoiceId, Long communityId) {
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "Invoices can only be marked paid by a verified payment or wallet settlement.");
    }

    public record GstBreakdown(
            BigDecimal taxableAmount,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal total
    ) {}
}
