package com.manacommunity.api.transactioncore.controller;

import com.manacommunity.api.transactioncore.dto.*;
import com.manacommunity.api.transactioncore.entity.TransactionReconciliationLog;
import com.manacommunity.api.transactioncore.service.ManaTransactionCoreService;
import com.manacommunity.api.transactioncore.service.TransactionReconciliationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@PreAuthorize("isAuthenticated()")
@RequestMapping("/api/v1/transactions")
@RequiredArgsConstructor
public class TransactionCoreController {

    private final ManaTransactionCoreService transactionCoreService;
    private final TransactionReconciliationService reconciliationService;

    @PostMapping("/intents")
    public ResponseEntity<PaymentIntentResponse> createPaymentIntent(
            @Valid @RequestBody PaymentIntentRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Payment intents must be created by a verified domain payment flow; this generic endpoint is disabled.");
    }

    @PostMapping("/intents/{intentId}/confirm")
    public ResponseEntity<PaymentIntentResponse> confirmPayment(
            @PathVariable String intentId,
            @RequestBody Map<String, String> confirmationData) {
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Payment confirmation is accepted only from a verified provider webhook.");
    }

    @PostMapping("/escrow/release")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<SettlementResult> releaseEscrow(
            @Valid @RequestBody EscrowReleaseRequest request) {
        return ResponseEntity.ok(transactionCoreService.releaseEscrow(request));
    }

    @PostMapping("/refunds")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<RefundResult> processRefund(
            @Valid @RequestBody RefundRequest request) {
        return ResponseEntity.ok(transactionCoreService.processRefund(request));
    }

    @GetMapping("/wallet/{residentId}/balance")
    public ResponseEntity<Map<String, Object>> getWalletBalance(
            @PathVariable Long residentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (!residentId.equals(principal.getId()) && !principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()))) {
            throw new AccessDeniedException("Wallet balance is available only to its owner.");
        }
        BigDecimal balance = transactionCoreService.getWalletBalance(residentId);
        return ResponseEntity.ok(Map.of(
                "residentId", residentId,
                "balance", balance,
                "currency", "INR"
        ));
    }

    @PostMapping("/reconciliation/run")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<TransactionReconciliationLog> runReconciliation(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
) {
        Long communityId = principal.getCommunityId();
        return ResponseEntity.ok(reconciliationService.runDailyReconciliation(date, communityId));
    }
}
