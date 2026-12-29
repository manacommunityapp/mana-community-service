package com.manacommunity.api.payments.controller;

import com.manacommunity.api.payments.entity.PaymentReceipt;
import com.manacommunity.api.payments.service.PaymentReceiptService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/payments/receipts")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PaymentReceiptController {
    private final PaymentReceiptService service;

    @GetMapping
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public List<PaymentReceipt> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listAll(PaymentControllerAuth.requireCommunityId(principal));
    }

    @GetMapping("/my")
    public List<PaymentReceipt> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listByUser(
                PaymentControllerAuth.requireCommunityId(principal),
                PaymentControllerAuth.requireUserId(principal));
    }

    @PostMapping
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public PaymentReceipt issue(@AuthenticationPrincipal UserPrincipal principal,
                                 @RequestBody PaymentReceipt receipt) {
        receipt.setId(null);
        receipt.setCommunityId(PaymentControllerAuth.requireCommunityId(principal));
        if (receipt.getUserId() == null) {
            receipt.setUserId(PaymentControllerAuth.requireUserId(principal));
        }
        return service.issue(receipt);
    }
}
