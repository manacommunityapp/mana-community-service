package com.manacommunity.api.transactioncore.controller;

import com.manacommunity.api.transactioncore.dto.*;
import com.manacommunity.api.transactioncore.service.ManaTransactionCoreService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@PreAuthorize("isAuthenticated()")
@RequestMapping({"/api/payments", "/api/v1/payments"})
@RequiredArgsConstructor
public class ManaPayController {

    private final ManaTransactionCoreService transactionCoreService;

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
            @RequestBody ConfirmPaymentRequest request) {
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Payment confirmation is accepted only from a verified provider webhook.");
    }

    @GetMapping("/receipts/{receiptNumber}")
    public ResponseEntity<ManaDigitalReceiptDto> getDigitalReceipt(
            @PathVariable String receiptNumber,
            @AuthenticationPrincipal UserPrincipal principal) {
        log.info("[ManaPay] getDigitalReceipt identifier={}", receiptNumber);
        return ResponseEntity.ok(transactionCoreService.getDigitalReceipt(receiptNumber, principal.getId()));
    }

    @GetMapping("/my-transactions")
    public ResponseEntity<List<PaymentIntentResponse>> getMyTransactions(
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(transactionCoreService.getMyTransactions(principal.getId(), page, size));
    }
}
