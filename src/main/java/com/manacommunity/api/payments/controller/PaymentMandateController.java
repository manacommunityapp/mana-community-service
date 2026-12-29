package com.manacommunity.api.payments.controller;

import com.manacommunity.api.payments.entity.PaymentMandate;
import com.manacommunity.api.payments.service.PaymentMandateService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/payments/mandates")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PaymentMandateController {
    private final PaymentMandateService service;

    @GetMapping
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public List<PaymentMandate> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listActive(PaymentControllerAuth.requireCommunityId(principal));
    }

    @GetMapping("/my")
    public List<PaymentMandate> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listByUser(
                PaymentControllerAuth.requireCommunityId(principal),
                PaymentControllerAuth.requireUserId(principal));
    }

    @PostMapping
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public PaymentMandate approve(@AuthenticationPrincipal UserPrincipal principal,
                                   @RequestBody PaymentMandate mandate) {
        mandate.setId(null);
        mandate.setCommunityId(PaymentControllerAuth.requireCommunityId(principal));
        if (mandate.getUserId() == null) {
            mandate.setUserId(PaymentControllerAuth.requireUserId(principal));
        }
        return service.approve(mandate);
    }

    @PutMapping("/{id}/cancel")
    public PaymentMandate cancel(@AuthenticationPrincipal UserPrincipal principal,
                                  @PathVariable Long id,
                                  @RequestBody(required = false) Map<String, String> body) {
        return service.cancel(
                PaymentControllerAuth.requireCommunityId(principal),
                id,
                PaymentControllerAuth.requireUserId(principal),
                PaymentControllerAuth.isFinanceStaff(principal),
                body != null ? body.get("reason") : null);
    }
}
