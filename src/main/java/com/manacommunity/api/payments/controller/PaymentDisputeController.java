package com.manacommunity.api.payments.controller;

import com.manacommunity.api.payments.entity.PaymentDispute;
import com.manacommunity.api.payments.service.PaymentDisputeService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/payments/disputes")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PaymentDisputeController {
    private final PaymentDisputeService service;

    @GetMapping
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public List<PaymentDispute> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listAll(PaymentControllerAuth.requireCommunityId(principal));
    }

    @GetMapping("/open")
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public List<PaymentDispute> open(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listOpen(PaymentControllerAuth.requireCommunityId(principal));
    }

    @GetMapping("/my")
    public List<PaymentDispute> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listByUser(
                PaymentControllerAuth.requireCommunityId(principal),
                PaymentControllerAuth.requireUserId(principal));
    }

    @PostMapping
    public PaymentDispute raise(@AuthenticationPrincipal UserPrincipal principal,
                                 @RequestBody PaymentDispute dispute) {
        dispute.setId(null);
        dispute.setCommunityId(PaymentControllerAuth.requireCommunityId(principal));
        dispute.setUserId(PaymentControllerAuth.requireUserId(principal));
        dispute.setStatus("OPEN");
        dispute.setAssignedTo(null);
        dispute.setResolution(null);
        dispute.setResolvedAt(null);
        return service.raise(dispute);
    }

    @PutMapping("/{id}/resolve")
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public PaymentDispute resolve(@AuthenticationPrincipal UserPrincipal principal,
                                   @PathVariable Long id,
                                   @RequestBody(required = false) Map<String, String> body) {
        return service.resolve(
                PaymentControllerAuth.requireCommunityId(principal),
                id,
                body != null ? body.get("resolution") : null);
    }
}
