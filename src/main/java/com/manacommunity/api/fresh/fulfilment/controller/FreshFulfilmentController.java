package com.manacommunity.api.fresh.fulfilment.controller;

import com.manacommunity.api.fresh.fulfilment.dto.FulfilmentGroupDto;
import com.manacommunity.api.fresh.fulfilment.dto.UpdateFulfilmentGroupStatusRequest;
import com.manacommunity.api.fresh.fulfilment.dto.VendorDeliveryDto;
import com.manacommunity.api.fresh.fulfilment.dto.VerifyHandoverRequest;
import com.manacommunity.api.fresh.fulfilment.service.FreshFulfilmentGroupService;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fresh/fulfilment")
@RequiredArgsConstructor
public class FreshFulfilmentController {

    private final FreshFulfilmentGroupService fulfilmentGroupService;

    @PostMapping("/orders/{orderId}/split")
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'VENDOR', 'VENDOR_ADMIN')")
    public ResponseEntity<List<FulfilmentGroupDto>> splitOrder(
            @PathVariable Long orderId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.splitOrderIntoFulfilmentGroups(orderId, principal));
    }

    @GetMapping("/orders/{orderId}/groups")
    @PreAuthorize("isAuthenticated()") // the service checks it is the buyer's, their vendor's or their society's
    public ResponseEntity<List<FulfilmentGroupDto>> getGroupsByOrder(
            @PathVariable Long orderId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.getFulfilmentGroupsByOrder(orderId, principal));
    }

    @GetMapping("/groups/{groupId}")
    @PreAuthorize("isAuthenticated()") // the service checks it is the buyer's, their vendor's or their society's
    public ResponseEntity<FulfilmentGroupDto> getGroupById(
            @PathVariable Long groupId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.getFulfilmentGroupById(groupId, principal));
    }

    @GetMapping("/vendors/{vendorId}/groups")
    @PreAuthorize("hasRole('ADMIN') or @freshSecurity.isVendorStaff(#principal, #vendorId)")
    public ResponseEntity<List<FulfilmentGroupDto>> getGroupsByVendor(
            @PathVariable Long vendorId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.getFulfilmentGroupsByVendor(vendorId, principal));
    }

    /** Today's deliveries for the vendors the signed-in person works for. Empty if they work for none. */
    @GetMapping("/my-deliveries")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<VendorDeliveryDto>> getMyDeliveries(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.getMyDeliveries(principal));
    }

    @PostMapping("/groups/{groupId}/status")
    @PreAuthorize("isAuthenticated()") // the service checks whose delivery it is
    public ResponseEntity<FulfilmentGroupDto> updateStatus(
            @PathVariable Long groupId,
            @Valid @RequestBody UpdateFulfilmentGroupStatusRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.updateStatus(groupId, req, principal));
    }

    @PostMapping("/groups/{groupId}/verify-handover")
    @PreAuthorize("isAuthenticated()") // the service checks whose delivery it is
    public ResponseEntity<FulfilmentGroupDto> verifyHandover(
            @PathVariable Long groupId,
            @Valid @RequestBody VerifyHandoverRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(fulfilmentGroupService.verifyHandover(groupId, req, principal));
    }
}
