package com.manacommunity.api.payments.controller;

import com.manacommunity.api.payments.entity.BillReminder;
import com.manacommunity.api.payments.service.BillReminderService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/payments/bill-reminders")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class BillReminderController {
    private final BillReminderService service;

    @GetMapping
    @PreAuthorize(PaymentControllerAuth.FINANCE_STAFF_EXPR)
    public List<BillReminder> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listAll(PaymentControllerAuth.requireCommunityId(principal));
    }

    @GetMapping("/my")
    public List<BillReminder> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return service.listByUser(
                PaymentControllerAuth.requireCommunityId(principal),
                PaymentControllerAuth.requireUserId(principal));
    }

    @PostMapping
    public BillReminder create(@AuthenticationPrincipal UserPrincipal principal,
                                @RequestBody BillReminder reminder) {
        reminder.setId(null);
        reminder.setCommunityId(PaymentControllerAuth.requireCommunityId(principal));
        reminder.setUserId(PaymentControllerAuth.requireUserId(principal));
        reminder.setPaid(false);
        reminder.setPaidAt(null);
        reminder.setReminderSent(false);
        return service.create(reminder);
    }

    @PutMapping("/{id}/paid")
    public BillReminder markPaid(@AuthenticationPrincipal UserPrincipal principal,
                                  @PathVariable Long id) {
        return service.markPaid(
                PaymentControllerAuth.requireCommunityId(principal),
                id,
                PaymentControllerAuth.requireUserId(principal),
                PaymentControllerAuth.isFinanceStaff(principal));
    }
}
