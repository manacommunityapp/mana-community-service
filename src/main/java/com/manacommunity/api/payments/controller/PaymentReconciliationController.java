package com.manacommunity.api.payments.controller;

import com.manacommunity.api.payments.entity.PaymentReconciliation;
import com.manacommunity.api.payments.service.PaymentReconciliationService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/payments/reconciliation")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT','ESTATE_MANAGER')")
public class PaymentReconciliationController {
    private final PaymentReconciliationService service;

    @GetMapping
    public List<PaymentReconciliation> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(ErpTenantGuard.requireCommunityId(principal));
    }

    @PostMapping
    public PaymentReconciliation create(@AuthenticationPrincipal UserPrincipal principal,
                                        @RequestBody PaymentReconciliation recon) {
        recon.setCommunityId(ErpTenantGuard.requireCommunityId(principal));
        return service.create(recon);
    }

    @PutMapping("/{id}/approve")
    public PaymentReconciliation approve(@AuthenticationPrincipal UserPrincipal principal,
                                         @PathVariable Long id) {
        return service.approve(
                ErpTenantGuard.requireCommunityId(principal),
                id,
                ErpTenantGuard.requireUserId(principal));
    }
}
