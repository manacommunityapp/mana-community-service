package com.manacommunity.api.payments.controller;

import com.manacommunity.api.payments.entity.PaymentTimelineEvent;
import com.manacommunity.api.payments.service.PaymentTimelineService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/payments/timeline")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PaymentTimelineController {
    private final PaymentTimelineService service;

    @GetMapping("/my")
    public List<PaymentTimelineEvent> mine(@AuthenticationPrincipal UserPrincipal principal,
                                            @RequestParam(defaultValue = "50") int limit) {
        return service.listForUser(
                PaymentControllerAuth.requireCommunityId(principal),
                PaymentControllerAuth.requireUserId(principal),
                Math.min(Math.max(limit, 1), 200));
    }

    @GetMapping
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public List<PaymentTimelineEvent> all(@AuthenticationPrincipal UserPrincipal principal,
                                           @RequestParam(defaultValue = "100") int limit) {
        return service.listForCommunity(
                PaymentControllerAuth.requireCommunityId(principal),
                Math.min(Math.max(limit, 1), 500));
    }

    @PostMapping
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public PaymentTimelineEvent record(@AuthenticationPrincipal UserPrincipal principal,
                                        @RequestBody PaymentTimelineEvent event) {
        event.setId(null);
        event.setCommunityId(PaymentControllerAuth.requireCommunityId(principal));
        if (event.getUserId() == null) {
            event.setUserId(PaymentControllerAuth.requireUserId(principal));
        }
        return service.record(event);
    }
}
