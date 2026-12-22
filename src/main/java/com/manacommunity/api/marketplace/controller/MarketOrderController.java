package com.manacommunity.api.marketplace.controller;

import com.manacommunity.api.marketplace.dto.MarketHandoverPassDto;
import com.manacommunity.api.marketplace.dto.MarketOrderRequest;
import com.manacommunity.api.marketplace.dto.MarketOrderResponse;
import com.manacommunity.api.marketplace.service.MarketHandoverSecurityService;
import com.manacommunity.api.marketplace.service.MarketOrderService;
import com.manacommunity.api.marketplace.service.MarketOrderStatusPolicy;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/marketplace/orders", "/api/v1/marketplace/orders"})
@RequiredArgsConstructor
public class MarketOrderController {

    private final MarketOrderService orderService;
    private final MarketHandoverSecurityService handoverSecurityService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping({"/purchases", "/mine"})
    @PreAuthorize("hasAuthority('View Marketplace')")
    public ResponseEntity<Page<MarketOrderResponse>> getMyPurchases(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(orderService.getMyPurchases(user.getId(), selectedCommunityId(user), pageable));
    }

    @GetMapping({"/sales", "/selling"})
    @PreAuthorize("hasAuthority('View Marketplace')")
    public ResponseEntity<Page<MarketOrderResponse>> getMySales(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        return ResponseEntity.ok(orderService.getMySales(user.getId(), selectedCommunityId(user), pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('View Marketplace')")
    public ResponseEntity<MarketOrderResponse> getById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        MarketOrderResponse order = orderService.getById(id);
        assertOrderAccess(caller, order, false);
        return ResponseEntity.ok(order);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('View Marketplace')")
    public ResponseEntity<MarketOrderResponse> createOrder(
            @Valid @RequestBody MarketOrderRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(orderService.createOrder(req, user, user.getCommunity()));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('View Marketplace')")
    public ResponseEntity<MarketOrderResponse> updateStatus(
            @PathVariable Long id,
            @RequestParam String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        MarketOrderResponse existing = orderService.getById(id);
        assertOrderAccess(caller, existing, true);
        boolean admin = caller.hasRole("SUPER_ADMIN") || caller.hasRole("ADMIN") || caller.hasRole("COMMUNITY_ADMIN");
        boolean seller = caller.getId() != null && caller.getId().equals(existing.getSellerId());
        boolean buyer = caller.getId() != null && caller.getId().equals(existing.getBuyerId());
        MarketOrderStatusPolicy.check(admin, seller, buyer, existing.getStatus(),
                MarketOrderStatusPolicy.parse(status), existing.getPaymentMethod(), existing.getPaymentStatus());
        return ResponseEntity.ok(orderService.updateStatus(id, status));
    }

    private void assertOrderAccess(AppUser caller, MarketOrderResponse order, boolean mutation) {
        if (caller.hasRole("SUPER_ADMIN")) {
            return;
        }
        Long callerCid = caller.getCommunity() != null ? caller.getCommunity().getId() : null;
        if (order.getCommunityId() != null && (callerCid == null || !callerCid.equals(order.getCommunityId()))) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community marketplace order access denied");
        }
        boolean isAdmin = caller.hasRole("ADMIN") || caller.hasRole("COMMUNITY_ADMIN");
        boolean isBuyer = caller.getId() != null && caller.getId().equals(order.getBuyerId());
        boolean isSeller = caller.getId() != null && caller.getId().equals(order.getSellerId());
        if (mutation ? (!isAdmin && !isSeller && !isBuyer) : (!isAdmin && !isSeller && !isBuyer)) {
            throw new org.springframework.security.access.AccessDeniedException("Only order participants or community admins may access this order");
        }
    }

    private Long selectedCommunityId(AppUser user) {
        if (user.getCommunity() == null || user.getCommunity().getId() == null) {
            throw new org.springframework.security.access.AccessDeniedException("Select an authorised community before viewing marketplace orders");
        }
        return user.getCommunity().getId();
    }

    /** The buyer asks for a PIN to give the seller at handover (it replaces any earlier one). */
    @PostMapping("/{id}/handover-pin")
    @PreAuthorize("hasAuthority('View Marketplace')")
    public ResponseEntity<MarketHandoverPassDto> issueHandoverPin(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        MarketOrderResponse existing = orderService.getById(id);
        assertOrderAccess(caller, existing, true);
        return ResponseEntity.ok(handoverSecurityService.issuePinToBuyer(id, caller));
    }

    /** The seller confirms handover by entering the PIN the buyer was given. */
    @PostMapping("/{id}/verify-otp")
    @PreAuthorize("hasAuthority('View Marketplace')")
    public ResponseEntity<MarketOrderResponse> verifyHandoverPin(
            @PathVariable Long id,
            @RequestParam String otp,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        MarketOrderResponse existing = orderService.getById(id);
        assertOrderAccess(caller, existing, true);
        if (caller.getId() == null || !caller.getId().equals(existing.getSellerId())) {
            throw new org.springframework.security.access.AccessDeniedException("Only the seller can confirm handover");
        }
        handoverSecurityService.verifyPinForOrder(id, otp, caller);
        return ResponseEntity.ok(orderService.getById(id));
    }

    @PostMapping("/verify-gate-pass")
    @PreAuthorize("hasAuthority('View Marketplace')")
    public ResponseEntity<MarketHandoverPassDto> verifyGatePass(
            @Valid @RequestBody MarketHandoverPassDto.VerifyRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(handoverSecurityService.verifyPassAtGate(req, user));
    }
}
