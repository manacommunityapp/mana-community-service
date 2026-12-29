package com.manacommunity.api.payments.controller;

import com.manacommunity.api.payments.entity.PaymentRequestLink;
import com.manacommunity.api.payments.service.PaymentRequestLinkService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/payments/request-links")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PaymentRequestLinkController {
    private final PaymentRequestLinkService service;

    @GetMapping("/my")
    public List<PaymentRequestLink> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listCreatedBy(
                PaymentControllerAuth.requireCommunityId(principal),
                PaymentControllerAuth.requireUserId(principal));
    }

    @PostMapping
    public PaymentRequestLink create(@AuthenticationPrincipal UserPrincipal principal,
                                      @RequestBody PaymentRequestLink link) {
        link.setId(null);
        link.setCommunityId(PaymentControllerAuth.requireCommunityId(principal));
        link.setCreatedBy(PaymentControllerAuth.requireUserId(principal));
        link.setPaid(false);
        link.setPaidAt(null);
        link.setPaidBy(null);
        return service.create(link);
    }

    @PutMapping("/{id}/paid")
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public PaymentRequestLink markPaid(@AuthenticationPrincipal UserPrincipal principal,
                                        @PathVariable Long id) {
        return service.markPaid(
                PaymentControllerAuth.requireCommunityId(principal),
                id,
                PaymentControllerAuth.requireUserId(principal));
    }
}
