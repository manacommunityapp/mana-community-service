package com.manacommunity.api.service;

import com.manacommunity.api.dto.AssetFinanceDashboardResponse;
import com.manacommunity.api.model.InvoiceStatus;
import com.manacommunity.api.model.ItemStatus;
import com.manacommunity.api.model.PaymentStatus;
import com.manacommunity.api.model.ProcurementStatus;
import com.manacommunity.api.model.PurchaseRequest;
import com.manacommunity.api.model.VendorInvoice;
import com.manacommunity.api.repository.BudgetAllocationRepository;
import com.manacommunity.api.repository.InventoryItemRepository;
import com.manacommunity.api.repository.PurchaseRequestRepository;
import com.manacommunity.api.repository.VendorInvoiceRepository;
import com.manacommunity.api.security.AccessRules;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

@Service
public class AssetFinanceDashboardService {

    private final InventoryItemRepository inventoryItemRepository;
    private final VendorInvoiceRepository vendorInvoiceRepository;
    private final BudgetAllocationRepository budgetAllocationRepository;
    private final PurchaseRequestRepository purchaseRequestRepository;

    public AssetFinanceDashboardService(InventoryItemRepository inventoryItemRepository,
                                        VendorInvoiceRepository vendorInvoiceRepository,
                                        BudgetAllocationRepository budgetAllocationRepository,
                                        PurchaseRequestRepository purchaseRequestRepository) {
        this.inventoryItemRepository = inventoryItemRepository;
        this.vendorInvoiceRepository = vendorInvoiceRepository;
        this.budgetAllocationRepository = budgetAllocationRepository;
        this.purchaseRequestRepository = purchaseRequestRepository;
    }

    public AssetFinanceDashboardResponse getDashboard(Long communityId, String financialYear) {
        Long scopedCommunityId = AccessRules.callersSociety(communityId);
        var allocations = budgetAllocationRepository.findByCommunityIdAndFinancialYearOrderByCategoryAsc(scopedCommunityId, financialYear);
        BigDecimal annualBudget = allocations.stream()
                .map(b -> b.getAllocatedAmount() != null ? b.getAllocatedAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal budgetSpent = allocations.stream()
                .map(b -> b.getSpentAmount() != null ? b.getSpentAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<VendorInvoice> invoices = vendorInvoiceRepository.findByCommunityIdOrderByCreatedAtDesc(scopedCommunityId);
        BigDecimal approvedInvoiceTotal = invoices.stream()
                .filter(i -> i.getStatus() == InvoiceStatus.APPROVED && i.getTotalAmount() != null)
                .map(VendorInvoice::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long pendingInvoices = invoices.stream().filter(i -> i.getStatus() == InvoiceStatus.PENDING).count();
        long outstandingBills = invoices.stream().filter(i -> i.getPaymentStatus() == PaymentStatus.PENDING).count();
        BigDecimal pendingPaymentAmount = invoices.stream()
                .filter(i -> i.getPaymentStatus() == PaymentStatus.PENDING && i.getTotalAmount() != null)
                .map(VendorInvoice::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<PurchaseRequest> requests = purchaseRequestRepository.findByCommunityIdOrderByCreatedAtDesc(scopedCommunityId);
        long requestedCount = requests.stream().filter(r -> r.getStatus() == ProcurementStatus.REQUESTED).count();
        long orderedCount = requests.stream().filter(r -> r.getStatus() == ProcurementStatus.PURCHASE_ORDERED).count();
        long receivedCount = requests.stream().filter(r -> r.getStatus() == ProcurementStatus.GOODS_RECEIVED).count();

        return AssetFinanceDashboardResponse.builder()
                .inventory(AssetFinanceDashboardResponse.InventorySummary.builder()
                        .totalAssets(inventoryItemRepository.countByCommunityId(scopedCommunityId))
                        .available(inventoryItemRepository.countByCommunityIdAndStatus(scopedCommunityId, ItemStatus.AVAILABLE))
                        .borrowed(inventoryItemRepository.countByCommunityIdAndStatus(scopedCommunityId, ItemStatus.BORROWED))
                        .maintenance(inventoryItemRepository.countByCommunityIdAndStatus(scopedCommunityId, ItemStatus.MAINTENANCE))
                        .lost(inventoryItemRepository.countByCommunityIdAndStatus(scopedCommunityId, ItemStatus.LOST))
                        .disposed(inventoryItemRepository.countByCommunityIdAndStatus(scopedCommunityId, ItemStatus.DISPOSED))
                        .build())
                .finance(AssetFinanceDashboardResponse.FinanceSummary.builder()
                        .annualBudget(annualBudget)
                        .spent(budgetSpent.max(approvedInvoiceTotal))
                        .available(annualBudget.subtract(budgetSpent))
                        .invoicesPending(pendingInvoices)
                        .outstandingVendorBills(outstandingBills)
                        .pendingPayments(pendingPaymentAmount)
                        .build())
                .procurement(AssetFinanceDashboardResponse.ProcurementSummary.builder()
                        .purchaseRequests(requests.size())
                        .pendingApproval(requestedCount)
                        .purchaseOrdered(orderedCount)
                        .goodsReceived(receivedCount)
                        .build())
                .build();
    }
}
