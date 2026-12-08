package com.manacommunity.api.procurement.service;

import com.manacommunity.api.accounting.dto.AccountingDtos;
import com.manacommunity.api.accounting.service.StatutoryTaxRuleService;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.finance.entity.SocietyVendorBill;
import com.manacommunity.api.finance.ledger.GeneralLedgerEntryService;
import com.manacommunity.api.finance.repository.SocietyVendorBillRepository;
import com.manacommunity.api.finance.service.AccountingFreezeChecker;
import com.manacommunity.api.procurement.entity.*;
import com.manacommunity.api.procurement.repository.*;
import com.manacommunity.api.service.BudgetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class ThreeWayMatchingService {

    private static final BigDecimal MAKER_CHECKER_THRESHOLD = new BigDecimal("50000");
    private static final BigDecimal AMOUNT_TOLERANCE_PERCENT = new BigDecimal("2"); // 2% tolerance

    private final ProcPurchaseOrderRepository poRepo;
    private final ProcGoodsReceiptRepository grnRepo;
    private final ProcVendorInvoiceRepository invoiceRepo;
    private final ProcApprovalWorkflowRepository approvalRepo;

    @Autowired(required = false)
    private GeneralLedgerEntryService generalLedgerEntryService;

    @Autowired(required = false)
    private StatutoryTaxRuleService statutoryTaxRuleService;

    @Autowired(required = false)
    private BudgetService budgetService;

    @Autowired(required = false)
    private AccountingFreezeChecker accountingFreezeChecker;

    @Autowired(required = false)
    private SocietyVendorBillRepository vendorBillRepository;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Transactional
    public MatchResult performThreeWayMatch(Long invoiceId) {
        ProcVendorInvoice invoice = invoiceRepo.findById(invoiceId)
                .orElseThrow(() -> new IllegalArgumentException("Invoice not found: " + invoiceId));

        ProcPurchaseOrder po = invoice.getPurchaseOrder();
        List<ProcGoodsReceipt> grns = grnRepo.findByPurchaseOrderId(po.getId());

        if (grns.isEmpty()) {
            invoice.setMatchResult(ProcVendorInvoice.MatchResult.NO_GRN);
            invoice.setMatchDiscrepancy("No Goods Receipt Note found for PO " + po.getPoNumber());
            invoice.setStatus(ProcVendorInvoice.InvoiceStatus.MATCH_FAILED);
            invoiceRepo.save(invoice);
            return new MatchResult(false, "NO_GRN", invoice.getMatchDiscrepancy(), null);
        }

        int totalReceived = grns.stream().mapToInt(ProcGoodsReceipt::getQuantityReceived).sum();
        BigDecimal totalReceivedValue = grns.stream().map(ProcGoodsReceipt::getReceivedValue).reduce(BigDecimal.ZERO, BigDecimal::add);

        List<String> discrepancies = new ArrayList<>();

        int poQuantity = po.getLineItems().stream().mapToInt(ProcPoLineItem::getQuantity).sum();
        boolean quantityMatch = totalReceived >= poQuantity;
        if (!quantityMatch) {
            discrepancies.add(String.format("Quantity: PO=%d, GRN=%d (short by %d)", poQuantity, totalReceived, poQuantity - totalReceived));
        }

        BigDecimal tolerance = po.getTotalAmount().multiply(AMOUNT_TOLERANCE_PERCENT).divide(new BigDecimal("100"));
        BigDecimal amountDiff = invoice.getInvoiceAmount().subtract(totalReceivedValue).abs();
        boolean amountMatch = amountDiff.compareTo(tolerance) <= 0;
        if (!amountMatch) {
            discrepancies.add(String.format("Amount: Invoice=₹%s, GRN=₹%s (diff=₹%s, tolerance=₹%s)",
                    invoice.getInvoiceAmount(), totalReceivedValue, amountDiff, tolerance));
        }

        if (discrepancies.isEmpty()) {
            invoice.setMatchResult(ProcVendorInvoice.MatchResult.FULL_MATCH);
            invoice.setStatus(ProcVendorInvoice.InvoiceStatus.MATCHED);
            invoiceRepo.save(invoice);

            if (invoice.getInvoiceAmount().compareTo(MAKER_CHECKER_THRESHOLD) > 0) {
                ProcApprovalWorkflow workflow = initiateApproval(invoice);
                return new MatchResult(true, "FULL_MATCH",
                        "PO → GRN → Invoice matched. Amount >" + MAKER_CHECKER_THRESHOLD + ", approval initiated.",
                        workflow.getId());
            }
            invoice.setStatus(ProcVendorInvoice.InvoiceStatus.APPROVED);
            invoiceRepo.save(invoice);
            postApprovedInvoiceToGlAndBudget(invoice);
            return new MatchResult(true, "FULL_MATCH", "PO → GRN → Invoice matched. Auto-approved (below threshold).", null);
        }

        ProcVendorInvoice.MatchResult result;
        if (!quantityMatch && !amountMatch) result = ProcVendorInvoice.MatchResult.BOTH_MISMATCH;
        else if (!quantityMatch) result = ProcVendorInvoice.MatchResult.QUANTITY_MISMATCH;
        else result = ProcVendorInvoice.MatchResult.AMOUNT_MISMATCH;

        invoice.setMatchResult(result);
        invoice.setMatchDiscrepancy(String.join("; ", discrepancies));
        invoice.setStatus(ProcVendorInvoice.InvoiceStatus.MATCH_FAILED);
        invoiceRepo.save(invoice);

        return new MatchResult(false, result.name(), String.join("; ", discrepancies), null);
    }

    @Transactional
    public ProcApprovalWorkflow initiateApproval(ProcVendorInvoice invoice) {
        ProcApprovalWorkflow workflow = new ProcApprovalWorkflow();
        workflow.setCommunityId(invoice.getCommunityId());
        workflow.setInvoiceId(invoice.getId());
        workflow.setPoNumber(invoice.getPurchaseOrder().getPoNumber());
        workflow.setInvoiceNumber(invoice.getInvoiceNumber());
        workflow.setAmount(invoice.getInvoiceAmount());
        workflow.setCurrentLevel(ProcApprovalWorkflow.ApprovalLevel.ESTATE_MANAGER);
        workflow.setStatus(ProcApprovalWorkflow.WorkflowStatus.PENDING);

        invoice.setStatus(ProcVendorInvoice.InvoiceStatus.PENDING_APPROVAL);
        invoiceRepo.save(invoice);

        log.info("Approval workflow initiated for invoice {} (₹{}), starting at ESTATE_MANAGER",
                invoice.getInvoiceNumber(), invoice.getInvoiceAmount());
        return approvalRepo.save(workflow);
    }

    @Transactional
    public ApprovalStepResult processApproval(Long workflowId, String approverId, boolean approved, String remarks) {
        ProcApprovalWorkflow wf = approvalRepo.findById(workflowId)
                .orElseThrow(() -> new IllegalArgumentException("Workflow not found: " + workflowId));

        if (wf.getStatus() == ProcApprovalWorkflow.WorkflowStatus.FULLY_APPROVED ||
            wf.getStatus() == ProcApprovalWorkflow.WorkflowStatus.REJECTED) {
            return new ApprovalStepResult(false, "Workflow already " + wf.getStatus(), wf.getStatus().name(), null);
        }

        if (!approved) {
            wf.setStatus(ProcApprovalWorkflow.WorkflowStatus.REJECTED);
            wf.setRejectedBy(approverId);
            wf.setRejectionReason(remarks);
            wf.setRejectedAt(LocalDateTime.now());
            approvalRepo.save(wf);

            ProcVendorInvoice invoice = invoiceRepo.findById(wf.getInvoiceId()).orElse(null);
            if (invoice != null) {
                invoice.setStatus(ProcVendorInvoice.InvoiceStatus.REJECTED);
                invoiceRepo.save(invoice);
            }
            log.info("Invoice {} REJECTED by {} at level {}", wf.getInvoiceNumber(), approverId, wf.getCurrentLevel());
            return new ApprovalStepResult(true, "Rejected by " + approverId, "REJECTED", null);
        }

        LocalDateTime now = LocalDateTime.now();
        switch (wf.getCurrentLevel()) {
            case ESTATE_MANAGER -> {
                wf.setEstateManagerId(approverId);
                wf.setEstateManagerApprovedAt(now);
                wf.setEstateManagerRemarks(remarks);
                wf.setStatus(ProcApprovalWorkflow.WorkflowStatus.ESTATE_MANAGER_APPROVED);
                wf.setCurrentLevel(ProcApprovalWorkflow.ApprovalLevel.TREASURER);
                approvalRepo.save(wf);
                return new ApprovalStepResult(true, "Estate Manager approved. Forwarded to Treasurer.",
                        "ESTATE_MANAGER_APPROVED", ProcApprovalWorkflow.ApprovalLevel.TREASURER.name());
            }
            case TREASURER -> {
                wf.setTreasurerId(approverId);
                wf.setTreasurerApprovedAt(now);
                wf.setTreasurerRemarks(remarks);
                wf.setStatus(ProcApprovalWorkflow.WorkflowStatus.TREASURER_APPROVED);
                wf.setCurrentLevel(ProcApprovalWorkflow.ApprovalLevel.SECRETARY);
                approvalRepo.save(wf);
                return new ApprovalStepResult(true, "Treasurer approved. Forwarded to Secretary.",
                        "TREASURER_APPROVED", ProcApprovalWorkflow.ApprovalLevel.SECRETARY.name());
            }
            case SECRETARY -> {
                wf.setSecretaryId(approverId);
                wf.setSecretaryApprovedAt(now);
                wf.setSecretaryRemarks(remarks);
                wf.setStatus(ProcApprovalWorkflow.WorkflowStatus.FULLY_APPROVED);
                approvalRepo.save(wf);

                ProcVendorInvoice invoice = invoiceRepo.findById(wf.getInvoiceId()).orElse(null);
                if (invoice != null) {
                    invoice.setStatus(ProcVendorInvoice.InvoiceStatus.APPROVED);
                    invoiceRepo.save(invoice);
                    postApprovedInvoiceToGlAndBudget(invoice);
                }
                log.info("Invoice {} FULLY APPROVED (₹{})", wf.getInvoiceNumber(), wf.getAmount());
                return new ApprovalStepResult(true, "Secretary approved. Invoice fully approved for payment.",
                        "FULLY_APPROVED", null);
            }
            default -> {
                return new ApprovalStepResult(false, "Unknown approval level", wf.getCurrentLevel().name(), null);
            }
        }
    }

    /**
     * Applies statutory TDS deduction via {@link StatutoryTaxRuleService} (or default Section 194C 2%)
     * and computes net payable amount.
     */
    public void applyStatutoryTds(ProcVendorInvoice invoice, String vendorPan, String tdsSection) {
        BigDecimal gross = invoice.getInvoiceAmount() != null ? invoice.getInvoiceAmount() : BigDecimal.ZERO;
        BigDecimal gst = invoice.getGstAmount() != null ? invoice.getGstAmount() : BigDecimal.ZERO;
        BigDecimal tds = invoice.getTdsDeducted() != null ? invoice.getTdsDeducted() : BigDecimal.ZERO;

        if (tds.compareTo(BigDecimal.ZERO) == 0 && gross.compareTo(BigDecimal.ZERO) > 0) {
            String section = tdsSection != null && !tdsSection.isBlank() ? tdsSection : "194C";
            if (statutoryTaxRuleService != null && vendorPan != null && !vendorPan.isBlank()) {
                long grossPaise = gross.multiply(new BigDecimal("100")).longValue();
                AccountingDtos.VendorTdsResult res = statutoryTaxRuleService.calculateVendorTds(
                        new AccountingDtos.VendorTdsRequest(
                                invoice.getCommunityId() != null ? invoice.getCommunityId() : 1L,
                                BudgetService.currentFinancialYearCode(),
                                (invoice.getInvoiceDate() != null ? invoice.getInvoiceDate() : LocalDate.now()).toString(),
                                invoice.getInvoiceNumber(),
                                vendorPan,
                                null,
                                section,
                                grossPaise,
                                true));
                tds = BigDecimal.valueOf(res.tdsDeductedPaise(), 2);
            } else if ("194J".equalsIgnoreCase(section)) {
                tds = gross.multiply(new BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP);
            } else if ("194C".equalsIgnoreCase(section) && gross.compareTo(new BigDecimal("30000")) > 0) {
                tds = gross.multiply(new BigDecimal("0.02")).setScale(2, RoundingMode.HALF_UP);
            }
        }
        invoice.setTdsDeducted(tds);
        invoice.setNetPayable(gross.add(gst).subtract(tds));
    }

    @Transactional
    public void postApprovedInvoiceToGlAndBudget(ProcVendorInvoice invoice) {
        LocalDate postDate = invoice.getInvoiceDate() != null ? invoice.getInvoiceDate() : LocalDate.now();
        if (accountingFreezeChecker != null && invoice.getCommunityId() != null) {
            accountingFreezeChecker.assertNotFrozen(invoice.getCommunityId(), postDate);
        }

        BigDecimal baseAmount = invoice.getInvoiceAmount() != null ? invoice.getInvoiceAmount() : BigDecimal.ZERO;
        BigDecimal gstAmount = invoice.getGstAmount() != null ? invoice.getGstAmount() : BigDecimal.ZERO;
        BigDecimal tdsAmount = invoice.getTdsDeducted() != null ? invoice.getTdsDeducted() : BigDecimal.ZERO;
        BigDecimal grossTotal = baseAmount.add(gstAmount);
        BigDecimal netPayable = invoice.getNetPayable() != null
                ? invoice.getNetPayable()
                : grossTotal.subtract(tdsAmount);

        if (budgetService != null && invoice.getCommunityId() != null) {
            String catRaw = invoice.getPurchaseOrder() != null ? invoice.getPurchaseOrder().getCategory() : "OpEx_Maintenance";
            budgetService.assertWithinBudgetAndConsume(
                    invoice.getCommunityId(),
                    BudgetService.currentFinancialYearCode(),
                    BudgetService.mapCategory(catRaw),
                    grossTotal);
        }

        if (generalLedgerEntryService != null && invoice.getCommunityId() != null && grossTotal.compareTo(BigDecimal.ZERO) > 0) {
            // Dr Repairs & Maintenance / Procurement Expense (5200), Cr Vendor Payables (2030)
            generalLedgerEntryService.postDoubleEntry(
                    invoice.getCommunityId(),
                    "5200", "2030",
                    grossTotal,
                    "Procurement invoice approved: " + invoice.getInvoiceNumber(),
                    "PROC_INVOICE",
                    "PROC-INV-" + invoice.getId(),
                    postDate);
            if (tdsAmount.compareTo(BigDecimal.ZERO) > 0) {
                // Dr Vendor Payables (2030), Cr TDS Payable (2150)
                generalLedgerEntryService.postDoubleEntry(
                        invoice.getCommunityId(),
                        "2030", "2150",
                        tdsAmount,
                        "TDS deducted on procurement invoice: " + invoice.getInvoiceNumber(),
                        "PROC_TDS",
                        "PROC-INV-" + invoice.getId(),
                        postDate);
            }
        }
        if (eventPublisher != null && invoice.getCommunityId() != null && invoice.getId() != null
                && grossTotal.compareTo(BigDecimal.ZERO) > 0) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(invoice.getCommunityId())
                    .sourceModule(SourceModule.VENDOR)
                    .sourceDocumentType("PROCUREMENT_INVOICE")
                    .sourceDocumentId(invoice.getId())
                    .postingType(FinancialPostingCommand.PostingType.PAYABLE_INVOICE_ISSUED)
                    .baseAmount(baseAmount)
                    .taxAmount(gstAmount)
                    .entryDate(postDate)
                    .narration("Procurement invoice approved: " + invoice.getInvoiceNumber())
                    .build()));
        }

        if (vendorBillRepository != null && invoice.getCommunityId() != null) {
            String billNo = "PROC-" + invoice.getInvoiceNumber();
            boolean exists = vendorBillRepository.findByCommunityIdOrderByCreatedAtDesc(invoice.getCommunityId())
                    .stream().anyMatch(b -> billNo.equals(b.getBillNumber()));
            if (!exists) {
                vendorBillRepository.save(SocietyVendorBill.builder()
                        .communityId(invoice.getCommunityId())
                        .billNumber(billNo)
                        .vendorName(invoice.getPurchaseOrder() != null ? invoice.getPurchaseOrder().getVendorName() : "Vendor")
                        .billDate(postDate)
                        .dueDate(invoice.getDueDate())
                        .description("3-way matched PO "
                                + (invoice.getPurchaseOrder() != null ? invoice.getPurchaseOrder().getPoNumber() : ""))
                        .grossAmount(baseAmount)
                        .gstAmount(gstAmount)
                        .tdsAmount(tdsAmount)
                        .netPayable(netPayable)
                        .balanceDue(netPayable)
                        .status(SocietyVendorBill.BillStatus.APPROVED)
                        .build());
            }
        }
    }

    public List<ProcApprovalWorkflow> getPendingApprovals(Long communityId, ProcApprovalWorkflow.ApprovalLevel level) {
        return approvalRepo.findByCommunityIdAndCurrentLevel(communityId, level);
    }

    public Map<String, Object> getMatchSummary(Long communityId) {
        List<ProcVendorInvoice> invoices = invoiceRepo.findByCommunityId(communityId);
        long matched = invoices.stream().filter(i -> i.getMatchResult() == ProcVendorInvoice.MatchResult.FULL_MATCH).count();
        long failed = invoices.stream().filter(i -> i.getStatus() == ProcVendorInvoice.InvoiceStatus.MATCH_FAILED).count();
        long pending = invoices.stream().filter(i -> i.getStatus() == ProcVendorInvoice.InvoiceStatus.PENDING_MATCH).count();
        long approved = invoices.stream().filter(i -> i.getStatus() == ProcVendorInvoice.InvoiceStatus.APPROVED).count();

        return Map.of("totalInvoices", invoices.size(), "matched", matched, "failed", failed,
                "pendingMatch", pending, "approved", approved,
                "pendingApproval", invoices.stream().filter(i -> i.getStatus() == ProcVendorInvoice.InvoiceStatus.PENDING_APPROVAL).count());
    }

    public record MatchResult(boolean matched, String resultType, String details, Long workflowId) {}
    public record ApprovalStepResult(boolean success, String message, String newStatus, String nextLevel) {}
}
