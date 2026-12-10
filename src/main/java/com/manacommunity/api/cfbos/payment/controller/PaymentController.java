package com.manacommunity.api.cfbos.payment.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.cfbos.payment.dto.PaymentResponse;
import com.manacommunity.api.cfbos.payment.dto.RecordPaymentRequest;
import com.manacommunity.api.cfbos.payment.entity.CfbosReceipt;
import com.manacommunity.api.cfbos.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/cfbos/payments")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('Manage Finance') or hasAuthority('Admin') or hasAuthority('Finance Admin')")
public class PaymentController {

    private final PaymentService paymentService;
    private final LoggedInUserService loggedInUserService;
    private final AppUserRepository userRepository;

    @PostMapping
    public ResponseEntity<PaymentResponse> recordPayment(@RequestBody RecordPaymentRequest request,
                                                         @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnResident(request.getResidentId(), principal);
        return ResponseEntity.ok(paymentService.recordPayment(request));
    }

    @GetMapping("/{id}")
    public ResponseEntity<PaymentResponse> getById(@PathVariable Long id,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        PaymentResponse payment = paymentService.getPaymentById(id);
        requireOwnResident(payment.getResidentId(), principal);
        return ResponseEntity.ok(payment);
    }

    @GetMapping("/resident/{residentId}")
    public ResponseEntity<List<PaymentResponse>> getByResident(@PathVariable Long residentId,
                                                               @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnResident(residentId, principal);
        return ResponseEntity.ok(paymentService.getPaymentsForResident(residentId));
    }

    @GetMapping("/resident/{residentId}/receipts")
    public ResponseEntity<List<CfbosReceipt>> getReceipts(@PathVariable Long residentId,
                                                          @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnResident(residentId, principal);
        return ResponseEntity.ok(paymentService.getReceiptsForResident(residentId));
    }

    private void requireOwnResident(Long residentId, UserPrincipal principal) {
        AccessRules.requireMayManage(loggedInUserService.resolve(principal),
                residentId == null ? null : userRepository.findById(residentId).orElse(null));
    }
}
