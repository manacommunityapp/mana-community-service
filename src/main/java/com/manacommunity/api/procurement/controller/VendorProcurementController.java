package com.manacommunity.api.procurement.controller;

import com.manacommunity.api.procurement.entity.*;
import com.manacommunity.api.procurement.repository.*;
import com.manacommunity.api.procurement.service.AmcSchedulerService;
import com.manacommunity.api.procurement.service.ThreeWayMatchingService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/vendor-procurement")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','ESTATE_MANAGER','FACILITY_MANAGER','TREASURER','SECRETARY','PRESIDENT','VENDOR_MANAGEMENT_ADMIN','ACCOUNTANT','MANAGER')")
@RequiredArgsConstructor
public class VendorProcurementController {

    private final ThreeWayMatchingService matchingService;
    private final AmcSchedulerService amcService;
    private final ProcPurchaseOrderRepository poRepo;
    private final ProcGoodsReceiptRepository grnRepo;
    private final ProcVendorInvoiceRepository invoiceRepo;
    private final ProcApprovalWorkflowRepository approvalRepo;
    private final ProcAmcContractRepository contractRepo;
    private final ProcMaintenanceScheduleRepository scheduleRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.service.BudgetService budgetService;

    @PostMapping("/purchase-orders")
    public ResponseEntity<ProcPurchaseOrder> createPurchaseOrder(
            @RequestBody CreatePoRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, req.communityId());
        BigDecimal totalAmount = req.totalAmount() != null ? req.totalAmount() : BigDecimal.ZERO;
        if (budgetService != null && req.category() != null) {
            var allocs = budgetService.getAllocations(
                    communityId, com.manacommunity.api.service.BudgetService.currentFinancialYearCode());
            var cat = com.manacommunity.api.service.BudgetService.mapCategory(req.category());
            allocs.stream().filter(a -> a.getCategory() == cat).findFirst().ifPresent(a -> {
                if (a.getAvailableAmount().compareTo(totalAmount) < 0) {
                    throw new IllegalStateException("PO exceeds available budget for " + cat
                            + ": available=₹" + a.getAvailableAmount() + ", requested=₹" + totalAmount);
                }
            });
        }
        ProcPurchaseOrder po = new ProcPurchaseOrder();
        po.setCommunityId(communityId);
        po.setPoNumber(req.poNumber() != null && !req.poNumber().isBlank()
                ? req.poNumber() : "PO-" + System.currentTimeMillis());
        po.setVendorName(req.vendorName());
        po.setVendorGstin(req.vendorGstin());
        po.setCategory(req.category() != null ? req.category() : "OpEx_Maintenance");
        po.setTotalAmount(totalAmount);
        po.setGstAmount(req.gstAmount() != null ? req.gstAmount() : BigDecimal.ZERO);
        po.setNetPayable(totalAmount.add(po.getGstAmount()));
        po.setDescription(req.description());
        po.setExpectedDeliveryDate(req.expectedDeliveryDate() != null ? req.expectedDeliveryDate() : LocalDate.now().plusDays(14));
        po.setRaisedBy(String.valueOf(ErpTenantGuard.requireUserId(principal)));
        po.setStatus(ProcPurchaseOrder.PoStatus.APPROVED);
        if (req.lineItems() != null) {
            for (PoLineRequest l : req.lineItems()) {
                ProcPoLineItem item = new ProcPoLineItem();
                item.setPurchaseOrder(po);
                item.setItemDescription(l.itemDescription());
                item.setQuantity(l.quantity());
                item.setUnitPrice(l.unitPrice());
                if (l.unit() != null) item.setUnit(l.unit());
                po.getLineItems().add(item);
            }
        }
        return ResponseEntity.ok(poRepo.save(po));
    }

    @PostMapping("/grn")
    public ResponseEntity<ProcGoodsReceipt> recordGrn(
            @RequestBody CreateGrnRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        ProcPurchaseOrder po = poRepo.findById(req.purchaseOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Purchase Order not found: " + req.purchaseOrderId()));
        ErpTenantGuard.requireSameCommunity(principal, po.getCommunityId());

        ProcGoodsReceipt grn = new ProcGoodsReceipt();
        grn.setGrnNumber(req.grnNumber() != null && !req.grnNumber().isBlank()
                ? req.grnNumber() : "GRN-" + System.currentTimeMillis());
        grn.setPurchaseOrder(po);
        grn.setCommunityId(po.getCommunityId());
        grn.setQuantityReceived(req.quantityReceived());
        grn.setReceivedValue(req.receivedValue() != null ? req.receivedValue() : po.getTotalAmount());
        grn.setReceivedBy(String.valueOf(ErpTenantGuard.requireUserId(principal)));
        grn.setReceivedAt(java.time.LocalDateTime.now());
        grn.setInspectionNotes(req.inspectionNotes());
        grn.setStatus(ProcGoodsReceipt.GrnStatus.INSPECTED_OK);
        ProcGoodsReceipt saved = grnRepo.save(grn);

        int poQty = po.getLineItems().stream().mapToInt(ProcPoLineItem::getQuantity).sum();
        int totalRec = grnRepo.findByPurchaseOrderId(po.getId()).stream().mapToInt(ProcGoodsReceipt::getQuantityReceived).sum();
        po.setStatus(totalRec >= poQty ? ProcPurchaseOrder.PoStatus.FULLY_RECEIVED : ProcPurchaseOrder.PoStatus.PARTIALLY_RECEIVED);
        poRepo.save(po);
        return ResponseEntity.ok(saved);
    }

    @PostMapping("/invoices")
    public ResponseEntity<ProcVendorInvoice> recordVendorInvoice(
            @RequestBody CreateVendorInvoiceRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        ProcPurchaseOrder po = poRepo.findById(req.purchaseOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Purchase Order not found: " + req.purchaseOrderId()));
        ErpTenantGuard.requireSameCommunity(principal, po.getCommunityId());

        ProcGoodsReceipt grn = req.goodsReceiptId() != null
                ? grnRepo.findById(req.goodsReceiptId()).orElse(null) : null;
        ProcVendorInvoice invoice = new ProcVendorInvoice();
        invoice.setInvoiceNumber(req.invoiceNumber() != null && !req.invoiceNumber().isBlank()
                ? req.invoiceNumber() : "VINV-" + System.currentTimeMillis());
        invoice.setPurchaseOrder(po);
        invoice.setGoodsReceipt(grn);
        invoice.setCommunityId(po.getCommunityId());
        invoice.setInvoiceAmount(req.invoiceAmount() != null ? req.invoiceAmount() : po.getTotalAmount());
        invoice.setGstAmount(req.gstAmount() != null ? req.gstAmount() : BigDecimal.ZERO);
        invoice.setInvoiceDate(req.invoiceDate() != null ? req.invoiceDate() : LocalDate.now());
        invoice.setDueDate(req.dueDate() != null ? req.dueDate() : LocalDate.now().plusDays(30));
        matchingService.applyStatutoryTds(invoice, req.vendorPan(), req.tdsSection());
        return ResponseEntity.ok(invoiceRepo.save(invoice));
    }

    @PostMapping("/amc/contracts")
    public ResponseEntity<ProcAmcContract> createAmcContract(
            @RequestBody ProcAmcContract contract,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, contract.getCommunityId());
        contract.setCommunityId(communityId);
        if (contract.getContractNumber() == null || contract.getContractNumber().isBlank()) {
            contract.setContractNumber("AMC-" + System.currentTimeMillis());
        }
        return ResponseEntity.ok(contractRepo.save(contract));
    }

    // === Three-Way Matching ===

    @PostMapping("/match/{invoiceId}")
    public ResponseEntity<ThreeWayMatchingService.MatchResult> performMatch(
            @PathVariable Long invoiceId,
            @AuthenticationPrincipal UserPrincipal principal) {
        ProcVendorInvoice inv = invoiceRepo.findById(invoiceId)
                .orElseThrow(() -> new IllegalArgumentException("Vendor invoice not found: " + invoiceId));
        ErpTenantGuard.requireSameCommunity(principal, inv.getCommunityId());
        return ResponseEntity.ok(matchingService.performThreeWayMatch(invoiceId));
    }

    @GetMapping("/match/summary/{communityId}")
    public ResponseEntity<Map<String, Object>> getMatchSummary(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(matchingService.getMatchSummary(scopedId));
    }

    @GetMapping("/invoices/{communityId}")
    public ResponseEntity<List<ProcVendorInvoice>> getInvoices(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(invoiceRepo.findByCommunityId(scopedId));
    }

    @GetMapping("/purchase-orders/{communityId}")
    public ResponseEntity<List<ProcPurchaseOrder>> getPurchaseOrders(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(poRepo.findByCommunityId(scopedId));
    }

    // === Maker-Checker Approvals ===

    @PostMapping("/approval/{workflowId}")
    public ResponseEntity<ThreeWayMatchingService.ApprovalStepResult> processApproval(
            @PathVariable Long workflowId,
            @RequestBody ApprovalRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        ProcApprovalWorkflow wf = approvalRepo.findById(workflowId)
                .orElseThrow(() -> new IllegalArgumentException("Approval workflow not found: " + workflowId));
        ErpTenantGuard.requireSameCommunity(principal, wf.getCommunityId());
        String actorId = String.valueOf(ErpTenantGuard.requireUserId(principal));
        return ResponseEntity.ok(matchingService.processApproval(workflowId, actorId, req.approved(), req.remarks()));
    }

    @GetMapping("/approvals/pending/{communityId}")
    public ResponseEntity<List<ProcApprovalWorkflow>> getPendingApprovals(
            @PathVariable Long communityId,
            @RequestParam(defaultValue = "ESTATE_MANAGER") ProcApprovalWorkflow.ApprovalLevel level,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(matchingService.getPendingApprovals(scopedId, level));
    }

    @GetMapping("/approvals/{communityId}")
    public ResponseEntity<List<ProcApprovalWorkflow>> getAllApprovals(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(approvalRepo.findByCommunityId(scopedId));
    }

    // === AMC Contracts ===

    @GetMapping("/amc/contracts/{communityId}")
    public ResponseEntity<List<ProcAmcContract>> getContracts(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(contractRepo.findByCommunityId(scopedId));
    }

    @GetMapping("/amc/contracts/{communityId}/category/{category}")
    public ResponseEntity<List<ProcAmcContract>> getContractsByCategory(
            @PathVariable Long communityId,
            @PathVariable String category,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(contractRepo.findByCommunityIdAndAssetCategory(scopedId, category));
    }

    @GetMapping("/amc/expiry-alerts/{communityId}")
    public ResponseEntity<List<AmcSchedulerService.ExpiryAlert>> getExpiryAlerts(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(amcService.checkAmcExpiries(scopedId));
    }

    @GetMapping("/amc/dashboard/{communityId}")
    public ResponseEntity<Map<String, Object>> getAmcDashboard(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(amcService.getDashboardSummary(scopedId));
    }

    // === Preventive Maintenance Schedules ===

    @PostMapping("/maintenance/generate/{communityId}")
    public ResponseEntity<AmcSchedulerService.GenerateResult> generateSchedules(
            @PathVariable Long communityId,
            @RequestParam(defaultValue = "3") int monthsAhead,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(amcService.generateSchedules(scopedId, monthsAhead));
    }

    @GetMapping("/maintenance/upcoming/{communityId}")
    public ResponseEntity<List<ProcMaintenanceSchedule>> getUpcomingMaintenance(
            @PathVariable Long communityId,
            @RequestParam(defaultValue = "30") int days,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(amcService.getUpcoming(scopedId, days));
    }

    @GetMapping("/maintenance/overdue/{communityId}")
    public ResponseEntity<List<ProcMaintenanceSchedule>> getOverdue(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(amcService.getOverdueSchedules(scopedId));
    }

    @PostMapping("/maintenance/complete/{scheduleId}")
    public ResponseEntity<ProcMaintenanceSchedule> completeSchedule(
            @PathVariable Long scheduleId,
            @RequestBody CompleteScheduleRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        ProcMaintenanceSchedule sched = scheduleRepo.findById(scheduleId)
                .orElseThrow(() -> new IllegalArgumentException("Maintenance schedule not found: " + scheduleId));
        ErpTenantGuard.requireSameCommunity(principal, sched.getCommunityId());
        return ResponseEntity.ok(amcService.completeSchedule(
                scheduleId, req.technicianName(), req.notes(), req.sparePartsUsed(), req.sparePartDetails()));
    }

    // === Demo Data ===

    @PostMapping("/demo/seed/{communityId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> seedDemoData(@PathVariable Long communityId) {
        // Create sample PO
        ProcPurchaseOrder po = new ProcPurchaseOrder();
        po.setCommunityId(communityId);
        po.setPoNumber("PO-" + System.currentTimeMillis());
        po.setVendorName("Schindler India Pvt Ltd");
        po.setVendorGstin("29AABCS1429B1ZB");
        po.setCategory("ELEVATOR");
        po.setTotalAmount(new BigDecimal("185000"));
        po.setGstAmount(new BigDecimal("33300"));
        po.setNetPayable(new BigDecimal("218300"));
        po.setRaisedBy("Estate Manager");
        po.setDescription("Annual elevator maintenance - Tower A (4 lifts)");
        po.setExpectedDeliveryDate(LocalDate.now().plusDays(15));
        po.setStatus(ProcPurchaseOrder.PoStatus.APPROVED);

        ProcPoLineItem item1 = new ProcPoLineItem();
        item1.setPurchaseOrder(po);
        item1.setItemDescription("Elevator servicing - quarterly");
        item1.setQuantity(4);
        item1.setUnitPrice(new BigDecimal("35000"));
        item1.setUnit("SERVICE");
        po.getLineItems().add(item1);

        ProcPoLineItem item2 = new ProcPoLineItem();
        item2.setPurchaseOrder(po);
        item2.setItemDescription("Wire rope replacement");
        item2.setQuantity(2);
        item2.setUnitPrice(new BigDecimal("12500"));
        item2.setUnit("SET");
        po.getLineItems().add(item2);

        po = poRepo.save(po);

        // Create GRN
        ProcGoodsReceipt grn = new ProcGoodsReceipt();
        grn.setGrnNumber("GRN-" + System.currentTimeMillis());
        grn.setPurchaseOrder(po);
        grn.setCommunityId(communityId);
        grn.setQuantityReceived(6);
        grn.setReceivedValue(new BigDecimal("185000"));
        grn.setReceivedBy("Security Supervisor");
        grn.setReceivedAt(java.time.LocalDateTime.now());
        grn.setStatus(ProcGoodsReceipt.GrnStatus.INSPECTED_OK);
        grn = grnRepo.save(grn);

        // Create Invoice
        ProcVendorInvoice invoice = new ProcVendorInvoice();
        invoice.setInvoiceNumber("INV-SCH-" + System.currentTimeMillis());
        invoice.setPurchaseOrder(po);
        invoice.setGoodsReceipt(grn);
        invoice.setCommunityId(communityId);
        invoice.setInvoiceAmount(new BigDecimal("185000"));
        invoice.setGstAmount(new BigDecimal("33300"));
        invoice.setTdsDeducted(new BigDecimal("1850"));
        invoice.setNetPayable(new BigDecimal("216450"));
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setDueDate(LocalDate.now().plusDays(30));
        invoice = invoiceRepo.save(invoice);

        // Create AMC contracts
        seedAmcContracts(communityId);

        return ResponseEntity.ok(Map.of("poId", po.getId(), "grnId", grn.getId(), "invoiceId", invoice.getId(),
                "message", "Demo data seeded: 1 PO, 1 GRN, 1 Invoice, AMC contracts for elevators & DGs"));
    }

    private void seedAmcContracts(Long communityId) {
        String[][] elevators = {
                {"ELV-TA-01", "Tower A Lift 1"}, {"ELV-TA-02", "Tower A Lift 2"},
                {"ELV-TB-01", "Tower B Lift 1"}, {"ELV-TB-02", "Tower B Lift 2"},
        };
        for (String[] elv : elevators) {
            ProcAmcContract c = new ProcAmcContract();
            c.setCommunityId(communityId);
            c.setContractNumber("AMC-ELV-" + elv[0]);
            c.setVendorName("Schindler India");
            c.setAssetCategory("ELEVATOR");
            c.setAssetIdentifier(elv[0]);
            c.setAnnualValue(new BigDecimal("85000"));
            c.setStartDate(LocalDate.now().minusMonths(6));
            c.setEndDate(LocalDate.now().plusMonths(6));
            c.setServiceIntervalDays(30);
            c.setSparePartThreshold(10);
            c.setContactPerson("Rajesh Kumar");
            c.setContactPhone("9876543210");
            c.setSlaResponseHours("4");
            contractRepo.save(c);
        }

        String[][] dgs = {{"DG-01", "DG Set 1 (500 KVA)"}, {"DG-02", "DG Set 2 (500 KVA)"}};
        for (String[] dg : dgs) {
            ProcAmcContract c = new ProcAmcContract();
            c.setCommunityId(communityId);
            c.setContractNumber("AMC-DG-" + dg[0]);
            c.setVendorName("Cummins Power Gen");
            c.setAssetCategory("DG_SET");
            c.setAssetIdentifier(dg[0]);
            c.setAnnualValue(new BigDecimal("120000"));
            c.setStartDate(LocalDate.now().minusMonths(10));
            c.setEndDate(LocalDate.now().plusDays(25));
            c.setWarrantyExpiry(LocalDate.now().plusDays(15));
            c.setServiceIntervalDays(90);
            c.setSparePartThreshold(5);
            c.setContactPerson("Suresh Verma");
            c.setContactPhone("9123456780");
            c.setSlaResponseHours("2");
            contractRepo.save(c);
        }

        ProcAmcContract stp = new ProcAmcContract();
        stp.setCommunityId(communityId);
        stp.setContractNumber("AMC-STP-01");
        stp.setVendorName("Enviro Water Minerals");
        stp.setAssetCategory("STP");
        stp.setAssetIdentifier("STP-01");
        stp.setAnnualValue(new BigDecimal("240000"));
        stp.setStartDate(LocalDate.now().minusMonths(3));
        stp.setEndDate(LocalDate.now().plusMonths(9));
        stp.setServiceIntervalDays(15);
        stp.setSparePartThreshold(8);
        stp.setContactPerson("Amit Sharma");
        stp.setContactPhone("9988776655");
        stp.setSlaResponseHours("6");
        contractRepo.save(stp);
    }

    // Request DTOs
    public record ApprovalRequest(String approverId, boolean approved, String remarks) {}
    public record CompleteScheduleRequest(String technicianName, String notes, int sparePartsUsed, String sparePartDetails) {}
    public record PoLineRequest(String itemDescription, int quantity, BigDecimal unitPrice, String unit) {}
    public record CreatePoRequest(Long communityId, String poNumber, String vendorName, String vendorGstin,
                                  String category, BigDecimal totalAmount, BigDecimal gstAmount,
                                  String description, LocalDate expectedDeliveryDate, List<PoLineRequest> lineItems) {}
    public record CreateGrnRequest(Long purchaseOrderId, String grnNumber, int quantityReceived,
                                   BigDecimal receivedValue, String inspectionNotes) {}
    public record CreateVendorInvoiceRequest(Long purchaseOrderId, Long goodsReceiptId, String invoiceNumber,
                                             BigDecimal invoiceAmount, BigDecimal gstAmount, String vendorPan,
                                             String tdsSection, LocalDate invoiceDate, LocalDate dueDate) {}
}
