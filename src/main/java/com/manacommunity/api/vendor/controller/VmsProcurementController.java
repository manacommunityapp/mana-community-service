package com.manacommunity.api.vendor.controller;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.vendor.dto.VmsProcurementDtos.*;
import com.manacommunity.api.vendor.service.VmsProcurementService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST endpoints for /api/vendor/procurement/** consumed by vendorProcurementService.ts.
 */
@RestController
@RequestMapping("/api/vendor/procurement")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','ESTATE_MANAGER','FACILITY_MANAGER','TREASURER','SECRETARY','PRESIDENT','VENDOR_MANAGEMENT_ADMIN','ACCOUNTANT','MANAGER')")
@RequiredArgsConstructor
public class VmsProcurementController {

    private final VmsProcurementService procurementService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/requests")
    public ResponseEntity<List<PurchaseRequestDto>> getRequests(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, null);
        return ResponseEntity.ok(procurementService.getRequests(communityId));
    }

    @PostMapping("/requests")
    public ResponseEntity<PurchaseRequestDto> createRequest(
            @RequestBody CreatePurchaseRequestCommand request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(procurementService.createRequest(caller, request));
    }

    @PostMapping("/requests/{id}/approve")
    public ResponseEntity<PurchaseRequestDto> approveRequest(
            @PathVariable Long id,
            @RequestParam(required = false) String approvalNotes,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(procurementService.approveRequest(caller, id, approvalNotes));
    }

    @GetMapping("/quotations")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','ESTATE_MANAGER','FACILITY_MANAGER','TREASURER','SECRETARY','PRESIDENT','VENDOR_MANAGEMENT_ADMIN','ACCOUNTANT','MANAGER','VENDOR')")
    public ResponseEntity<List<QuotationDto>> getQuotations(
            @RequestParam(required = false) Long requestId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, null);
        return ResponseEntity.ok(procurementService.getQuotations(communityId, requestId));
    }

    @PostMapping("/quotations")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','ESTATE_MANAGER','FACILITY_MANAGER','TREASURER','SECRETARY','PRESIDENT','VENDOR_MANAGEMENT_ADMIN','ACCOUNTANT','MANAGER','VENDOR')")
    public ResponseEntity<QuotationDto> createQuotation(
            @RequestBody CreateQuotationCommand request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(procurementService.createQuotation(caller, request));
    }

    @GetMapping("/orders")
    public ResponseEntity<List<PurchaseOrderDto>> getOrders(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, null);
        return ResponseEntity.ok(procurementService.getOrders(communityId));
    }

    @PostMapping("/orders")
    public ResponseEntity<PurchaseOrderDto> createOrder(
            @RequestBody CreatePurchaseOrderCommand request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(procurementService.createOrder(caller, request));
    }

    @PostMapping("/orders/{id}/status")
    public ResponseEntity<PurchaseOrderDto> updateOrderStatus(
            @PathVariable Long id,
            @RequestParam String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, null);
        return ResponseEntity.ok(procurementService.updateOrderStatus(communityId, id, status));
    }

    @GetMapping("/grn")
    public ResponseEntity<List<GoodsReceiptDto>> getGoodsReceipts(
            @RequestParam(required = false) Long orderId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, null);
        return ResponseEntity.ok(procurementService.getGoodsReceipts(communityId, orderId));
    }

    @PostMapping("/grn")
    public ResponseEntity<GoodsReceiptDto> createGoodsReceipt(
            @RequestBody CreateGoodsReceiptCommand request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(procurementService.createGoodsReceipt(caller, request));
    }

    @PostMapping("/invoices/{invoiceId}/match-3way")
    public ResponseEntity<ThreeWayMatchResultDto> verifyThreeWayMatch(
            @PathVariable Long invoiceId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, null);
        return ResponseEntity.ok(procurementService.performThreeWayMatch(communityId, invoiceId));
    }
}
