package com.manacommunity.api.transactioncore.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.shared.sequence.service.DocumentSequenceService;
import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.entity.CfbosWallet;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.transactioncore.dto.*;
import com.manacommunity.api.transactioncore.entity.TransactionEscrow;
import com.manacommunity.api.transactioncore.entity.TransactionIntent;
import com.manacommunity.api.transactioncore.enums.PaymentRail;
import com.manacommunity.api.transactioncore.enums.RefundDestination;
import com.manacommunity.api.transactioncore.enums.TransactionIntentStatus;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.notification.event.PaymentCapturedEvent;
import com.manacommunity.api.transactioncore.event.TransactionCapturedEvent;
import com.manacommunity.api.transactioncore.repository.TransactionEscrowRepository;
import com.manacommunity.api.transactioncore.repository.TransactionIntentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ManaTransactionCoreService {

    private final TransactionIntentRepository intentRepository;
    private final TransactionEscrowRepository escrowRepository;
    private final WalletEngine walletEngine;
    private final AccountingEngine accountingEngine;
    private final DocumentSequenceService documentSequenceService;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public PaymentIntentResponse createPaymentIntent(PaymentIntentRequest request) {
        if (request == null || request.getDomain() == null || request.getAmount() == null
                || request.getAmount().signum() <= 0 || request.getIdempotencyKey() == null
                || request.getIdempotencyKey().isBlank() || request.getIdempotencyKey().length() > 128
                || request.getOrderReferenceId() == null || request.getOrderReferenceId().isBlank()
                || request.getOrderReferenceId().length() > 64) {
            throw new IllegalArgumentException("Valid domain, reference, idempotency key, and positive amount are required.");
        }
        BigDecimal walletAmount = request.getWalletDeductionAmount() != null
                ? request.getWalletDeductionAmount() : BigDecimal.ZERO;
        if (walletAmount.signum() < 0 || walletAmount.compareTo(request.getAmount()) > 0) {
            throw new IllegalArgumentException("Wallet deduction must be between zero and the payment amount.");
        }
        if (request.getPayerId() == null || request.getPayerId() <= 0 || request.getCommunityId() == null
                || request.getCommunityId() <= 0) {
            throw new IllegalArgumentException("A valid payer and community are required for a payment intent.");
        }
        if (request.getCurrency() != null && !"INR".equalsIgnoreCase(request.getCurrency())) {
            throw new IllegalArgumentException("Only INR payments are supported.");
        }
        if (request.isHoldInEscrow()) {
            throw paymentIntegrationUnavailable();
        }

        log.info("Creating PaymentIntent domain={} orderRef={} payerId={} amount={}",
                request.getDomain(), request.getOrderReferenceId(), request.getPayerId(), request.getAmount());

        Optional<TransactionIntent> existing = intentRepository.findByIdempotencyKey(request.getIdempotencyKey());
        if (existing.isPresent()) {
            if (!Objects.equals(existing.get().getPayerId(), request.getPayerId())
                    || !Objects.equals(existing.get().getCommunityId(), request.getCommunityId())
                    || existing.get().getAmount().compareTo(request.getAmount()) != 0
                    || existing.get().getDomain() != request.getDomain()
                    || !Objects.equals(existing.get().getOrderReferenceId(), request.getOrderReferenceId())
                    || (existing.get().getWalletDeductionAmount() != null
                    ? existing.get().getWalletDeductionAmount() : BigDecimal.ZERO).compareTo(walletAmount) != 0) {
                throw new IllegalArgumentException("Idempotency key is already bound to a different payment.");
            }
            if (existing.get().getGatewayAmount() != null && existing.get().getGatewayAmount().signum() > 0) {
                throw paymentIntegrationUnavailable();
            }
            log.info("Returning existing PaymentIntent intentId={} for idempotencyKey={}",
                    existing.get().getIntentId(), request.getIdempotencyKey());
            return mapToResponse(existing.get());
        }

        String intentId = "TXN-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        String receiptNumber = "RCP-" + intentId.replace("TXN-", "");

        BigDecimal totalAmount = request.getAmount();
        BigDecimal gatewayAmount = totalAmount.subtract(walletAmount);
        if (gatewayAmount.signum() > 0) {
            throw paymentIntegrationUnavailable();
        }
        if (walletAmount.signum() <= 0) {
            throw new IllegalArgumentException("A positive wallet deduction is required while gateway payments are unavailable.");
        }

        String splitsJson = null;
        String metadataJson = null;
        try {
            if (request.getSplits() != null) {
                splitsJson = objectMapper.writeValueAsString(request.getSplits());
            }
            if (request.getMetadata() != null) {
                metadataJson = objectMapper.writeValueAsString(request.getMetadata());
            }
        } catch (Exception e) {
            log.warn("Failed to serialize splits or metadata: {}", e.getMessage());
        }

        Long payerId = request.getPayerId();
        String title = request.getTitle() != null && !request.getTitle().isBlank() ? request.getTitle() : "Mana " + request.getDomain() + " Payment";
        String upiVpa = null;
        String upiIntentUri = null;

        TransactionIntent intent = TransactionIntent.builder()
                .intentId(intentId)
                .idempotencyKey(request.getIdempotencyKey())
                .domain(request.getDomain())
                .orderReferenceId(request.getOrderReferenceId())
                .communityId(request.getCommunityId())
                .payerId(payerId)
                .payerName(request.getPayerName())
                .payerEmail(request.getPayerEmail())
                .payerPhone(request.getPayerPhone())
                .payerUnit(request.getPayerUnit())
                .title(title)
                .amount(totalAmount)
                .currency("INR")
                .status(TransactionIntentStatus.INITIATED)
                .paymentRail(PaymentRail.WALLET)
                .walletDeductionAmount(walletAmount)
                .gatewayAmount(gatewayAmount)
                .upiVpa(upiVpa)
                .upiIntentUri(upiIntentUri)
                .escrowHeld(request.isHoldInEscrow())
                .escrowReleaseCondition(request.getEscrowReleaseCondition())
                .receiptNumber(receiptNumber)
                .splitsJson(splitsJson)
                .metadataJson(metadataJson)
                .remarks(request.getRemarks())
                .createdAt(LocalDateTime.now())
                .expiresAt(LocalDateTime.now().plusHours(24))
                .build();

        walletEngine.debitWallet(payerId, walletAmount,
                WalletTransactionType.BILL_PAYMENT, request.getDomain().name(), 0L,
                "Payment for " + request.getDomain() + " ref #" + request.getOrderReferenceId());
        boolean escrow = request.isHoldInEscrow();
        intent.setStatus(escrow ? TransactionIntentStatus.ESCROW_HELD : TransactionIntentStatus.CAPTURED);
        intent.setPaidAt(LocalDateTime.now());
        TransactionIntent saved = intentRepository.save(intent);
        if (!escrow) {
            postCapturedJournalEntry(saved);
            saved = intentRepository.save(saved);
        }

        if (request.isHoldInEscrow()) {
            String escrowId = "ESC-" + intentId.replace("TXN-", "");
            TransactionEscrow escrowRecord = TransactionEscrow.builder()
                    .escrowId(escrowId)
                    .intentId(intentId)
                    .heldAmount(totalAmount)
                    .releasedAmount(BigDecimal.ZERO)
                    .releaseCondition(request.getEscrowReleaseCondition())
                    .status("HELD")
                    .createdAt(LocalDateTime.now())
                    .build();
            escrowRepository.save(escrowRecord);
        }

        publishCaptureEvents(saved);

        return mapToResponse(saved);
    }

    @Transactional
    public PaymentIntentResponse confirmPayment(ConfirmPaymentRequest req) {
        TransactionIntent intent = intentRepository.findByIntentId(req.getIntentId())
                .orElseThrow(() -> new ResourceNotFoundException("TransactionIntent not found: " + req.getIntentId()));

        if (req.getGatewayPaymentId() == null || req.getGatewayPaymentId().isBlank()
                || req.getGatewayOrderId() == null || req.getGatewayOrderId().isBlank()) {
            throw new IllegalArgumentException("Verified provider order and payment IDs are required.");
        }
        if (intent.getStatus() == TransactionIntentStatus.CAPTURED
                || intent.getStatus() == TransactionIntentStatus.ESCROW_HELD) {
            if (Objects.equals(intent.getGatewayPaymentId(), req.getGatewayPaymentId())
                    && Objects.equals(intent.getGatewayOrderId(), req.getGatewayOrderId())) {
                return mapToResponse(intent);
            }
            throw new IllegalStateException("Payment intent has already been captured by another transaction.");
        }
        if (intent.getStatus() != TransactionIntentStatus.INITIATED) {
            throw new IllegalStateException("Only initiated payment intents can be captured.");
        }

        if (intent.getGatewayAmount() == null || intent.getGatewayAmount().signum() <= 0
                || intent.getGatewayOrderId() == null
                || !intent.getGatewayOrderId().equals(req.getGatewayOrderId())) {
            throw paymentIntegrationUnavailable();
        }

        if (req.getGatewayPaymentId() != null) {
            intent.setGatewayPaymentId(req.getGatewayPaymentId());
        }
        if (req.getGatewayOrderId() != null) {
            intent.setGatewayOrderId(req.getGatewayOrderId());
        }
        if (req.getUtr() != null) {
            intent.setUtr(req.getUtr());
        }
        if (req.getRail() != null) {
            intent.setPaymentRail(req.getRail());
        }

        intent.setPaidAt(LocalDateTime.now());

        if (intent.isEscrowHeld()) {
            intent.setStatus(TransactionIntentStatus.ESCROW_HELD);
        } else {
            intent.setStatus(TransactionIntentStatus.CAPTURED);
            postCapturedJournalEntry(intent);
        }

        intent.setUpdatedAt(LocalDateTime.now());
        TransactionIntent updated = intentRepository.save(intent);
        publishCaptureEvents(updated);
        return mapToResponse(updated);
    }

    @Transactional
    public SettlementResult releaseEscrow(EscrowReleaseRequest request) {
        throw paymentIntegrationUnavailable();
    }

    @Transactional
    public RefundResult processRefund(RefundRequest request) {
        if (request == null || request.getIntentId() == null || request.getIntentId().isBlank()
                || request.getRefundAmount() == null || request.getRefundAmount().signum() <= 0
                || request.getReason() == null || request.getReason().isBlank()) {
            throw new IllegalArgumentException("Intent, positive refund amount, and reason are required.");
        }
        log.info("Processing refund for intentId={} amount={} dest={}",
                request.getIntentId(), request.getRefundAmount(), request.getDestination());

        TransactionIntent intent = intentRepository.findByIntentId(request.getIntentId())
                .orElseThrow(() -> new ResourceNotFoundException("TransactionIntent not found: " + request.getIntentId()));

        if (intent.getStatus() == TransactionIntentStatus.REFUNDED
                || intent.getStatus() == TransactionIntentStatus.PARTIALLY_REFUNDED) {
            throw new IllegalStateException("This payment has already been refunded.");
        }
        if (intent.getStatus() != TransactionIntentStatus.CAPTURED
                && intent.getStatus() != TransactionIntentStatus.ESCROW_HELD) {
            throw new IllegalStateException("Only captured payments can be refunded.");
        }
        if (request.getRefundAmount().compareTo(intent.getAmount()) != 0) {
            throw new IllegalArgumentException("Only a full refund is supported until cumulative partial-refund tracking is configured.");
        }
        if (request.getDestination() != RefundDestination.WALLET_INSTANT) {
            throw paymentIntegrationUnavailable();
        }

        String refundId = "REF-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase();

        if (request.getDestination() == RefundDestination.WALLET_INSTANT) {
            walletEngine.creditWallet(intent.getPayerId(), request.getRefundAmount(),
                    WalletTransactionType.REFUND, intent.getDomain().name(), intent.getId(),
                    "Refund for " + intent.getDomain() + " ref #" + intent.getOrderReferenceId() + ": " + request.getReason());
        }

        boolean isFullRefund = request.getRefundAmount().compareTo(intent.getAmount()) >= 0;
        intent.setStatus(isFullRefund ? TransactionIntentStatus.REFUNDED : TransactionIntentStatus.PARTIALLY_REFUNDED);
        intent.setUpdatedAt(LocalDateTime.now());
        intentRepository.save(intent);

        escrowRepository.findByIntentId(intent.getIntentId()).ifPresent(escrow -> {
            escrow.setRefundedAmount(escrow.getRefundedAmount().add(request.getRefundAmount()));
            if (escrow.getRefundedAmount().compareTo(escrow.getHeldAmount()) >= 0) {
                escrow.setStatus("REFUNDED");
            }
            escrowRepository.save(escrow);
        });

        String journalEntryNumber = postRefundJournalEntry(intent, request.getRefundAmount(), request.getDestination());

        return RefundResult.builder()
                .refundId(refundId)
                .intentId(intent.getIntentId())
                .amountRefunded(request.getRefundAmount())
                .destination(request.getDestination())
                .status(intent.getStatus())
                .journalEntryNumber(journalEntryNumber)
                .refundedAt(LocalDateTime.now())
                .message("Refund processed successfully")
                .build();
    }

    public BigDecimal getWalletBalance(Long residentId) {
        CfbosWallet wallet = walletEngine.getOrCreateWallet(residentId);
        return wallet != null && wallet.getBalance() != null ? wallet.getBalance() : BigDecimal.ZERO;
    }

    private PaymentIntentResponse mapToResponse(TransactionIntent intent) {
        String escrowId = intent.isEscrowHeld() ? "ESC-" + intent.getIntentId().replace("TXN-", "") : null;
        List<PaymentSplit> splits = deserializeSplits(intent.getSplitsJson());

        return PaymentIntentResponse.builder()
                .intentId(intent.getIntentId())
                .idempotencyKey(intent.getIdempotencyKey())
                .domain(intent.getDomain())
                .orderReferenceId(intent.getOrderReferenceId())
                .communityId(intent.getCommunityId())
                .payerId(intent.getPayerId())
                .amount(intent.getAmount())
                .currency(intent.getCurrency())
                .status(intent.getStatus())
                .paymentRail(intent.getPaymentRail())
                .gatewayOrderId(intent.getGatewayOrderId())
                .gatewayKeyId(null)
                .upiVpa(intent.getUpiVpa())
                .upiIntentUri(intent.getUpiIntentUri())
                .upiQrString(intent.getUpiIntentUri())
                .receiptNumber(intent.getReceiptNumber())
                .escrowId(escrowId)
                .escrowHeld(intent.isEscrowHeld())
                .splits(splits)
                .createdAt(intent.getCreatedAt())
                .expiresAt(intent.getExpiresAt())
                .build();
    }

    private List<PaymentSplit> deserializeSplits(String json) {
        if (json == null || json.isBlank()) return Collections.emptyList();
        try {
            return objectMapper.readValue(json, new TypeReference<List<PaymentSplit>>() {});
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private void postCapturedJournalEntry(TransactionIntent intent) {
        try {
            boolean walletFunded = intent.getGatewayAmount() == null || intent.getGatewayAmount().signum() == 0;
            String debitAccount = walletFunded ? "2010" : "1002";
            JournalEntryRequest jeReq = JournalEntryRequest.builder()
                    .entryDate(LocalDate.now())
                    .sourceModule(SourceModule.PAYMENT)
                    .sourceDocumentType("TRANSACTION_CORE")
                    .sourceDocumentId(intent.getId())
                    .narration("Captured payment for " + intent.getDomain() + " order #" + intent.getOrderReferenceId())
                    .lines(List.of(
                            JournalEntryRequest.LineRequest.builder()
                                    .accountCode(debitAccount)
                                    .debitAmount(intent.getAmount())
                                    .creditAmount(BigDecimal.ZERO)
                                    .narration(walletFunded ? "Debit Resident Wallet Liability" : "Debit Gateway In-Transit")
                                    .build(),
                            JournalEntryRequest.LineRequest.builder()
                                    .accountCode("4001")
                                    .debitAmount(BigDecimal.ZERO)
                                    .creditAmount(intent.getAmount())
                                    .narration("Credit Revenue for " + intent.getDomain())
                                    .build()
                    ))
                    .build();
            JournalEntry entry = accountingEngine.createAndPostJournalEntry(jeReq);
            if (entry == null || entry.getEntryNumber() == null || entry.getEntryNumber().isBlank()) {
                throw new IllegalStateException("Accounting engine did not return a posted journal entry.");
            }
            intent.setJournalEntryNumber(entry.getEntryNumber());
        } catch (Exception e) {
            log.error("Could not post GL journal entry for capture: {}", e.getMessage(), e);
            throw new IllegalStateException("Payment capture could not be recorded in the general ledger.", e);
        }
    }

    private String postRefundJournalEntry(TransactionIntent intent, BigDecimal amount, RefundDestination destination) {
        try {
            String creditAccount = destination == RefundDestination.WALLET_INSTANT ? "2010" : "1002";
            JournalEntryRequest jeReq = JournalEntryRequest.builder()
                    .entryDate(LocalDate.now())
                    .sourceModule(SourceModule.PAYMENT)
                    .sourceDocumentType("TRANSACTION_REFUND")
                    .sourceDocumentId(intent.getId())
                    .narration("Refund for " + intent.getDomain() + " order #" + intent.getOrderReferenceId())
                    .lines(List.of(
                            JournalEntryRequest.LineRequest.builder()
                                    .accountCode("4001")
                                    .debitAmount(amount)
                                    .creditAmount(BigDecimal.ZERO)
                                    .narration("Debit Revenue Reversal")
                                    .build(),
                            JournalEntryRequest.LineRequest.builder()
                                    .accountCode(creditAccount)
                                    .debitAmount(BigDecimal.ZERO)
                                    .creditAmount(amount)
                                    .narration("Credit Refund Destination (" + destination + ")")
                                    .build()
                    ))
                    .build();
            JournalEntry entry = accountingEngine.createAndPostJournalEntry(jeReq);
            if (entry == null || entry.getEntryNumber() == null || entry.getEntryNumber().isBlank()) {
                throw new IllegalStateException("Accounting engine did not return a posted journal entry.");
            }
            return entry.getEntryNumber();
        } catch (Exception e) {
            log.error("Could not post GL journal entry for refund: {}", e.getMessage(), e);
            throw new IllegalStateException("Refund could not be recorded in the general ledger.", e);
        }
    }

    public ManaDigitalReceiptDto getDigitalReceipt(String receiptOrIntentNumber, Long payerId) {
        TransactionIntent intent = intentRepository.findByReceiptNumber(receiptOrIntentNumber)
                .or(() -> intentRepository.findByIntentId(receiptOrIntentNumber))
                .orElseThrow(() -> new ResourceNotFoundException("Receipt not found for identifier: " + receiptOrIntentNumber));
        if (!Objects.equals(intent.getPayerId(), payerId)) {
            throw new org.springframework.security.access.AccessDeniedException("Receipt belongs to another payer.");
        }

        if (intent.getStatus() != TransactionIntentStatus.CAPTURED
                && intent.getStatus() != TransactionIntentStatus.ESCROW_HELD) {
            throw new IllegalStateException("A receipt is available only after verified payment capture.");
        }

        return ManaDigitalReceiptDto.builder()
                .receiptNumber(intent.getReceiptNumber())
                .receiptDate(intent.getPaidAt())
                .transactionNumber(intent.getIntentId())
                .orderReferenceId(intent.getOrderReferenceId())
                .domain(intent.getDomain())
                .status(intent.getStatus())
                .payerName(intent.getPayerName() != null ? intent.getPayerName() : "Community Member")
                .payerUnit(intent.getPayerUnit() != null ? intent.getPayerUnit() : "Resident Unit")
                .payerPhone(intent.getPayerPhone())
                .paymentRail(intent.getPaymentRail())
                .amount(intent.getAmount())
                .taxAmount(null)
                .convenienceFee(null)
                .totalAmount(intent.getAmount())
                .utr(intent.getUtr())
                .gatewayRef(intent.getGatewayPaymentId())
                .societyName(null)
                .societyGstin(null)
                .societyAddress(null)
                .notes(intent.getRemarks() != null ? intent.getRemarks() : intent.getTitle())
                .verifiedStamp(false)
                .build();
    }

    public List<PaymentIntentResponse> getMyTransactions(Long payerId, int page, int size) {
        if (payerId == null || payerId <= 0 || page < 0 || size < 1) {
            throw new IllegalArgumentException("Valid payer and page values are required.");
        }
        org.springframework.data.domain.Pageable pageable = org.springframework.data.domain.PageRequest.of(page, Math.min(size, 100),
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt"));
        return intentRepository.findByPayerId(payerId, pageable)
                .map(this::mapToResponse)
                .getContent();
    }

    private org.springframework.web.server.ResponseStatusException paymentIntegrationUnavailable() {
        return new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "External payment, refund, and payout operations are unavailable until their verified provider integrations are configured.");
    }

    private void publishCaptureEvents(TransactionIntent intent) {
        try {
            eventPublisher.publishEvent(TransactionCapturedEvent.builder()
                    .intentId(intent.getIntentId())
                    .orderReferenceId(intent.getOrderReferenceId())
                    .domain(intent.getDomain())
                    .payerId(intent.getPayerId())
                    .payerName(intent.getPayerName())
                    .payerPhone(intent.getPayerPhone())
                    .payerUnit(intent.getPayerUnit())
                    .amount(intent.getAmount())
                    .paymentRail(intent.getPaymentRail())
                    .utr(intent.getUtr())
                    .gatewayPaymentId(intent.getGatewayPaymentId())
                    .gatewayOrderId(intent.getGatewayOrderId())
                    .receiptNumber(intent.getReceiptNumber())
                    .capturedAt(intent.getPaidAt() != null ? intent.getPaidAt() : LocalDateTime.now())
                    .intent(intent)
                    .build());

            if (intent.getPayerPhone() != null && !intent.getPayerPhone().isBlank()) {
                eventPublisher.publishEvent(new PaymentCapturedEvent(
                        intent.getPayerId(),
                        intent.getPayerPhone(),
                        intent.getPayerName() != null ? intent.getPayerName() : "Community Member",
                        intent.getAmount(),
                        intent.getOrderReferenceId(),
                        intent.getGatewayPaymentId() != null ? intent.getGatewayPaymentId() : intent.getIntentId()
                ));
            }
        } catch (Exception e) {
            log.warn("Failed to publish capture events for intentId={}: {}", intent.getIntentId(), e.getMessage());
        }
    }
}
