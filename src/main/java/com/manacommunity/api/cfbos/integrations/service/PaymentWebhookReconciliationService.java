package com.manacommunity.api.cfbos.integrations.service;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoice;
import com.manacommunity.api.cfbos.invoice.enums.InvoiceStatus;
import com.manacommunity.api.cfbos.invoice.repository.CfbosInvoiceRepository;
import com.manacommunity.api.cfbos.payment.entity.CfbosPayment;
import com.manacommunity.api.cfbos.payment.enums.PaymentStatus;
import com.manacommunity.api.cfbos.payment.repository.CfbosPaymentRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.finance.ledger.GeneralLedgerEntryService;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.repository.RazorpayOrderRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.transactioncore.dto.ConfirmPaymentRequest;
import com.manacommunity.api.transactioncore.entity.TransactionIntent;
import com.manacommunity.api.transactioncore.enums.PaymentRail;
import com.manacommunity.api.transactioncore.repository.TransactionIntentRepository;
import com.manacommunity.api.transactioncore.service.ManaTransactionCoreService;
import com.manacommunity.api.trip.p2p.service.TripP2PCollectService;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.Callable;

@Service
@Slf4j
@RequiredArgsConstructor
public class PaymentWebhookReconciliationService {

    private final CfbosPaymentRepository paymentRepository;
    private final TransactionIntentRepository intentRepository;
    private final ManaTransactionCoreService transactionCoreService;
    /** Used for durable webhook idempotency — checks the DB unique index on webhook_event_id. */
    private final RazorpayOrderRepository razorpayOrderRepository;
    private final TripP2PCollectService tripP2PCollectService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CfbosInvoiceRepository cfbosInvoiceRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private InvoiceRepository invoiceRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GeneralLedgerEntryService generalLedgerEntryService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    private final java.util.Set<String> processedEventIds = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public boolean isEventProcessed(String eventId) {
        if (eventId == null || eventId.trim().isEmpty()) {
            return false;
        }
        return processedEventIds.contains(eventId) || razorpayOrderRepository.existsByWebhookEventId(eventId);
    }

    public boolean tryAcquireLock(String eventId) {
        if (eventId == null || eventId.trim().isEmpty()) {
            return true;
        }
        // Durable check: if the event is already persisted in razorpay_order or processed in-memory, skip.
        return !processedEventIds.contains(eventId) && !razorpayOrderRepository.existsByWebhookEventId(eventId);
    }

    public void markEventProcessed(String eventId) {
        if (eventId != null && !eventId.trim().isEmpty()) {
            if (processedEventIds.size() > 10_000) {
                processedEventIds.clear();
            }
            processedEventIds.add(eventId);
            log.info("[IDEMPOTENCY] Event {} recorded (durable via razorpay_order.webhook_event_id)", eventId);
        }
    }

    @org.springframework.transaction.annotation.Transactional
    public boolean processRazorpayWebhook(Map<String, Object> payload, String signature) {
        String eventId = payload != null && payload.containsKey("id") ? String.valueOf(payload.get("id")) : null;
        log.info("Processing Razorpay webhook event: {}, eventId={}", payload != null ? payload.get("event") : null, eventId);

        if (eventId != null) {
            if (!tryAcquireLock(eventId)) {
                log.warn("[DUPLICATE] Duplicate Razorpay webhook ignored for eventId={}", eventId);
                return true;
            }
        }

        try {
            String eventName = payload != null && payload.containsKey("event") ? String.valueOf(payload.get("event")) : null;
            if ("payment.captured".equals(eventName) || "order.paid".equals(eventName)) {
                handleRazorpayPaymentCaptured(payload);
            }
            // P2P UPI Collect: dispatch after main payment-order handling (no-op if not a P2P payment)
            String p2pPaymentId = extractRazorpayPaymentId(payload);
            if (p2pPaymentId != null && eventName != null) {
                try {
                    tripP2PCollectService.handleCollectCallback(p2pPaymentId, eventName);
                } catch (Exception p2pEx) {
                    log.warn("[TripP2P] Webhook callback error for paymentId={}: {}", p2pPaymentId, p2pEx.getMessage());
                }
            }
            markEventProcessed(eventId);
            return true;
        } catch (Exception e) {
            log.error("Error processing Razorpay webhook event {}: {}", eventId, e.getMessage(), e);
            throw e;
        }
    }

    @SuppressWarnings("unchecked")
    private void handleRazorpayPaymentCaptured(Map<String, Object> payload) {
        if (payload == null || !payload.containsKey("payload")) {
            return;
        }

        Map<String, Object> payloadData = (Map<String, Object>) payload.get("payload");
        if (payloadData == null) return;

        Map<String, Object> paymentWrapper = (Map<String, Object>) payloadData.get("payment");
        Map<String, Object> paymentEntity = paymentWrapper != null ? (Map<String, Object>) paymentWrapper.get("entity") : null;

        Map<String, Object> orderWrapper = (Map<String, Object>) payloadData.get("order");
        Map<String, Object> orderEntity = orderWrapper != null ? (Map<String, Object>) orderWrapper.get("entity") : null;

        String paymentId = paymentEntity != null ? (String) paymentEntity.get("id") : null;
        String orderId = paymentEntity != null && paymentEntity.get("order_id") != null
                ? (String) paymentEntity.get("order_id")
                : (orderEntity != null ? (String) orderEntity.get("id") : null);
        String method = paymentEntity != null ? (String) paymentEntity.get("method") : null;

        String rrn = null;
        if (paymentEntity != null && paymentEntity.containsKey("acquirer_data") && paymentEntity.get("acquirer_data") instanceof Map) {
            Map<String, Object> acquirerData = (Map<String, Object>) paymentEntity.get("acquirer_data");
            if (acquirerData != null) {
                if (acquirerData.containsKey("rrn")) {
                    rrn = String.valueOf(acquirerData.get("rrn"));
                } else if (acquirerData.containsKey("upi_transaction_id")) {
                    rrn = String.valueOf(acquirerData.get("upi_transaction_id"));
                }
            }
        }

        String intentId = null;
        String orderRef = null;
        if (paymentEntity != null && paymentEntity.containsKey("notes") && paymentEntity.get("notes") instanceof Map) {
            Map<String, Object> notes = (Map<String, Object>) paymentEntity.get("notes");
            if (notes != null) {
                if (notes.containsKey("intentId")) intentId = String.valueOf(notes.get("intentId"));
                if (notes.containsKey("orderReferenceId")) orderRef = String.valueOf(notes.get("orderReferenceId"));
            }
        }

        PaymentRail rail = PaymentRail.UPI;
        if ("card".equalsIgnoreCase(method)) {
            rail = PaymentRail.CARD;
        } else if ("netbanking".equalsIgnoreCase(method)) {
            rail = PaymentRail.NET_BANKING;
        } else if ("wallet".equalsIgnoreCase(method)) {
            rail = PaymentRail.WALLET;
        } else if ("upi".equalsIgnoreCase(method)) {
            rail = PaymentRail.UPI_INTENT;
        }

        // Locate TransactionIntent
        Optional<TransactionIntent> intentOpt = Optional.empty();
        if (intentId != null && !intentId.isBlank()) {
            intentOpt = intentRepository.findByIntentId(intentId);
        }
        if (intentOpt.isEmpty() && orderId != null && !orderId.isBlank()) {
            intentOpt = intentRepository.findByGatewayOrderId(orderId);
        }
        if (intentOpt.isEmpty() && orderRef != null && !orderRef.isBlank()) {
            intentOpt = intentRepository.findByOrderReferenceId(orderRef);
        }

        if (intentOpt.isPresent()) {
            TransactionIntent intent = intentOpt.get();
            if (paymentEntity != null && paymentEntity.get("amount") instanceof Number rawAmount) {
                java.math.BigDecimal paidAmount = java.math.BigDecimal.valueOf(rawAmount.longValue(), 2);
                java.math.BigDecimal expectedAmount =
                        (intent.getGatewayAmount() != null && intent.getGatewayAmount().signum() > 0)
                                ? intent.getGatewayAmount()
                                : intent.getAmount();
                if (expectedAmount != null && paidAmount.compareTo(expectedAmount) != 0) {
                    log.error("[WebhookAmountMismatch] Intent {} expected={} got={} paymentId={}",
                            intent.getIntentId(), expectedAmount, paidAmount, paymentId);
                    return;
                }
            }
            log.info("[WebhookMatch] Matched TransactionIntent {} for orderId={}, paymentId={}",
                    intent.getIntentId(), orderId, paymentId);

            transactionCoreService.confirmPayment(ConfirmPaymentRequest.builder()
                    .intentId(intent.getIntentId())
                    .gatewayPaymentId(paymentId)
                    .gatewayOrderId(orderId)
                    .utr(rrn)
                    .rail(rail)
                    .build());
        } else {
            reconcileCfbosOrMaintenanceInvoice(orderId, paymentId, rrn, paymentEntity);
        }
    }

    @SuppressWarnings("unchecked")
    private void reconcileCfbosOrMaintenanceInvoice(String orderId,
                                                    String paymentId,
                                                    String rrn,
                                                    Map<String, Object> paymentEntity) {
        BigDecimal paidAmount = null;
        if (paymentEntity != null && paymentEntity.get("amount") instanceof Number rawAmount) {
            paidAmount = BigDecimal.valueOf(rawAmount.longValue(), 2);
        }

        // 1. Settle matching CfbosPayment if present by gateway order/payment reference
        Optional<CfbosPayment> cfbosPaymentOpt = Optional.empty();
        if (orderId != null && !orderId.isBlank()) {
            cfbosPaymentOpt = paymentRepository.findByGatewayReference(orderId);
        }
        if (cfbosPaymentOpt.isEmpty() && paymentId != null && !paymentId.isBlank()) {
            cfbosPaymentOpt = paymentRepository.findByGatewayReference(paymentId);
        }
        if (cfbosPaymentOpt.isPresent()) {
            CfbosPayment cfbosPayment = cfbosPaymentOpt.get();
            if (paidAmount != null && cfbosPayment.getAmount() != null
                    && paidAmount.compareTo(cfbosPayment.getAmount()) != 0) {
                log.error("[WebhookAmountMismatch] CfbosPayment {} expected={} got={}",
                        cfbosPayment.getPaymentNumber(), cfbosPayment.getAmount(), paidAmount);
                return;
            }
            cfbosPayment.setStatus(PaymentStatus.SUCCESS);
            if (paymentId != null) {
                cfbosPayment.setGatewayReference(paymentId);
            }
            paymentRepository.save(cfbosPayment);
        }

        // 2. Settle matching CfbosInvoice via Razorpay notes (cfbosInvoiceId / cfbosInvoiceNumber)
        Map<String, Object> notes = (paymentEntity != null && paymentEntity.get("notes") instanceof Map)
                ? (Map<String, Object>) paymentEntity.get("notes") : Map.of();

        Optional<CfbosInvoice> cfbosInvOpt = Optional.empty();
        if (cfbosInvoiceRepository != null) {
            Object rawCfbosId = notes.get("cfbosInvoiceId");
            if (rawCfbosId != null) {
                try {
                    cfbosInvOpt = cfbosInvoiceRepository.findById(Long.parseLong(rawCfbosId.toString()));
                } catch (NumberFormatException ignored) {}
            }
            if (cfbosInvOpt.isEmpty() && notes.get("cfbosInvoiceNumber") != null) {
                cfbosInvOpt = cfbosInvoiceRepository.findByInvoiceNumber(notes.get("cfbosInvoiceNumber").toString());
            }
        }
        if (cfbosInvOpt.isPresent()) {
            CfbosInvoice cfbosInv = cfbosInvOpt.get();
            BigDecimal expected = cfbosInv.getBalanceDue() != null && cfbosInv.getBalanceDue().compareTo(BigDecimal.ZERO) > 0
                    ? cfbosInv.getBalanceDue() : cfbosInv.getTotalAmount();
            if (paidAmount != null && expected != null && paidAmount.compareTo(expected) != 0) {
                log.error("[WebhookAmountMismatch] CfbosInvoice {} expected={} got={}",
                        cfbosInv.getInvoiceNumber(), expected, paidAmount);
                return;
            }
            BigDecimal settled = paidAmount != null ? paidAmount : (expected != null ? expected : BigDecimal.ZERO);
            cfbosInv.setAmountPaid((cfbosInv.getAmountPaid() != null ? cfbosInv.getAmountPaid() : BigDecimal.ZERO).add(settled));
            cfbosInv.setBalanceDue(BigDecimal.ZERO);
            cfbosInv.setStatus(InvoiceStatus.PAID);
            cfbosInvoiceRepository.save(cfbosInv);
            if (generalLedgerEntryService != null && cfbosInv.getCommunityId() != null && settled.compareTo(BigDecimal.ZERO) > 0) {
                generalLedgerEntryService.postDoubleEntry(
                        cfbosInv.getCommunityId(),
                        "1010", "1100",
                        settled,
                        "Razorpay payment " + (rrn != null ? rrn : paymentId) + " for " + cfbosInv.getInvoiceNumber(),
                        "PAYMENT",
                        "CFBOS-INV-" + cfbosInv.getId(),
                        java.time.LocalDate.now());
            }
            if (eventPublisher != null && cfbosInv.getCommunityId() != null && settled.compareTo(BigDecimal.ZERO) > 0) {
                eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                        .communityId(cfbosInv.getCommunityId())
                        .sourceModule(SourceModule.BILLING)
                        .sourceDocumentType("WEBHOOK_CFBOS_INV")
                        .sourceDocumentId(cfbosInv.getId())
                        .postingType(FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                        .baseAmount(settled)
                        .entryDate(java.time.LocalDate.now())
                        .narration("Razorpay payment " + (rrn != null ? rrn : paymentId) + " for " + cfbosInv.getInvoiceNumber())
                        .clearReceivable(true)
                        .build()));
            }
            return;
        }

        // 3. Fallback: settle legacy maintenance Invoice if invoiceId is specified in webhook notes
        final BigDecimal expectedPaidAmount = paidAmount;
        if (invoiceRepository != null && notes.get("invoiceId") != null) {
            try {
                Long invId = Long.parseLong(notes.get("invoiceId").toString());
                invoiceRepository.findById(invId).ifPresent(inv -> {
                    if (expectedPaidAmount != null && inv.getTotalAmount() != null
                            && expectedPaidAmount.compareTo(inv.getTotalAmount()) != 0) {
                        log.error("[WebhookAmountMismatch] Invoice {} expected={} got={}",
                                inv.getId(), inv.getTotalAmount(), expectedPaidAmount);
                        return;
                    }
                    inv.setStatus("PAID");
                    inv.setPaidAt(java.time.LocalDateTime.now());
                    invoiceRepository.save(inv);
                    if (generalLedgerEntryService != null && inv.getCommunity() != null && inv.getTotalAmount() != null) {
                        generalLedgerEntryService.postDoubleEntry(
                                inv.getCommunity().getId(),
                                "1010", "1100",
                                inv.getTotalAmount(),
                                "Webhook settlement for " + inv.getInvoiceNumber(),
                                "PAYMENT",
                                "INV-" + inv.getId(),
                                java.time.LocalDate.now());
                    }
                    if (eventPublisher != null && inv.getCommunity() != null && inv.getTotalAmount() != null
                            && inv.getTotalAmount().compareTo(BigDecimal.ZERO) > 0) {
                        eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                                .communityId(inv.getCommunity().getId())
                                .sourceModule(SourceModule.MAINTENANCE)
                                .sourceDocumentType("WEBHOOK_INV")
                                .sourceDocumentId(inv.getId())
                                .postingType(FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                                .baseAmount(inv.getTotalAmount())
                                .entryDate(java.time.LocalDate.now())
                                .narration("Webhook settlement for " + inv.getInvoiceNumber())
                                .clearReceivable(true)
                                .build()));
                    }
                });
            } catch (NumberFormatException ignored) {}
        }
    }

    @SuppressWarnings("unchecked")
    private String extractRazorpayPaymentId(Map<String, Object> payload) {
        if (payload == null || !payload.containsKey("payload")) return null;
        try {
            Map<String, Object> payloadData = (Map<String, Object>) payload.get("payload");
            if (payloadData == null) return null;
            Map<String, Object> paymentWrapper = (Map<String, Object>) payloadData.get("payment");
            Map<String, Object> paymentEntity = paymentWrapper != null
                    ? (Map<String, Object>) paymentWrapper.get("entity") : null;
            return paymentEntity != null ? (String) paymentEntity.get("id") : null;
        } catch (Exception e) {
            return null;
        }
    }

    public <T> T executeWithRetry(String operationName, int maxAttempts, long initialBackoffMs, Callable<T> callable) throws Exception {
        int attempt = 0;
        long currentBackoff = initialBackoffMs;
        Exception lastException = null;

        while (attempt < maxAttempts) {
            attempt++;
            try {
                return callable.call();
            } catch (Exception e) {
                lastException = e;
                log.warn("[RETRY] {} failed on attempt {}/{}: {}", operationName, attempt, maxAttempts, e.getMessage());
                if (attempt >= maxAttempts) {
                    break;
                }
                try {
                    Thread.sleep(currentBackoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw ie;
                }
                currentBackoff *= 2;
            }
        }
        log.error("[RETRY EXHAUSTED] {} failed after {} attempts", operationName, maxAttempts);
        throw lastException != null ? lastException : new RuntimeException("Operation failed after retries: " + operationName);
    }

    public CfbosReconciliationReport reconcilePayments(List<GatewaySettlementItem> gatewayRecords) {
        String reportId = "REC-CFBOS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        log.info("[RECONCILIATION] Reconciling {} gateway records for report {}", gatewayRecords.size(), reportId);

        int matched = 0;
        int amountMismatch = 0;
        int statusMismatch = 0;
        int missingInternal = 0;
        BigDecimal totalGw = BigDecimal.ZERO;
        BigDecimal totalInt = BigDecimal.ZERO;
        List<CfbosReconciliationReport.DiscrepancyItem> discrepancies = new ArrayList<>();

        for (GatewaySettlementItem item : gatewayRecords) {
            BigDecimal gwAmt = item.getAmount() != null ? item.getAmount() : BigDecimal.ZERO;
            totalGw = totalGw.add(gwAmt);

            Optional<CfbosPayment> paymentOpt = paymentRepository.findByGatewayReference(item.getGatewayReference());
            if (paymentOpt.isEmpty()) {
                missingInternal++;
                discrepancies.add(CfbosReconciliationReport.DiscrepancyItem.builder()
                        .gatewayReference(item.getGatewayReference())
                        .gatewayAmount(gwAmt)
                        .internalAmount(BigDecimal.ZERO)
                        .type("MISSING_INTERNAL")
                        .reason("Payment captured on gateway but missing in internal CFBOS ledger")
                        .build());
                continue;
            }

            CfbosPayment payment = paymentOpt.get();
            BigDecimal intAmt = payment.getAmount() != null ? payment.getAmount() : BigDecimal.ZERO;
            totalInt = totalInt.add(intAmt);

            boolean amountsMatch = gwAmt.compareTo(intAmt) == 0;
            boolean statusesMatch = "captured".equalsIgnoreCase(item.getStatus()) && payment.getStatus() == PaymentStatus.SUCCESS;

            if (amountsMatch && statusesMatch) {
                matched++;
            } else if (!amountsMatch) {
                amountMismatch++;
                discrepancies.add(CfbosReconciliationReport.DiscrepancyItem.builder()
                        .gatewayReference(item.getGatewayReference())
                        .gatewayAmount(gwAmt)
                        .internalAmount(intAmt)
                        .type("AMOUNT_MISMATCH")
                        .reason(String.format("Amount mismatch: Gateway %s vs Internal %s", gwAmt, intAmt))
                        .build());
            } else {
                statusMismatch++;
                discrepancies.add(CfbosReconciliationReport.DiscrepancyItem.builder()
                        .gatewayReference(item.getGatewayReference())
                        .gatewayAmount(gwAmt)
                        .internalAmount(intAmt)
                        .type("STATUS_MISMATCH")
                        .reason(String.format("Status mismatch: Gateway %s vs Internal %s", item.getStatus(), payment.getStatus()))
                        .build());
            }
        }

        return CfbosReconciliationReport.builder()
                .reportId(reportId)
                .totalRecords(gatewayRecords.size())
                .matchedCount(matched)
                .amountMismatchCount(amountMismatch)
                .statusMismatchCount(statusMismatch)
                .missingInternalCount(missingInternal)
                .totalGatewayAmount(totalGw)
                .totalInternalAmount(totalInt)
                .discrepancies(discrepancies)
                .build();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GatewaySettlementItem {
        private String gatewayReference;
        private BigDecimal amount;
        private String status;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CfbosReconciliationReport {
        private String reportId;
        private int totalRecords;
        private int matchedCount;
        private int amountMismatchCount;
        private int statusMismatchCount;
        private int missingInternalCount;
        private BigDecimal totalGatewayAmount;
        private BigDecimal totalInternalAmount;
        @Builder.Default
        private List<DiscrepancyItem> discrepancies = new ArrayList<>();

        @Data
        @Builder
        @NoArgsConstructor
        @AllArgsConstructor
        public static class DiscrepancyItem {
            private String gatewayReference;
            private BigDecimal gatewayAmount;
            private BigDecimal internalAmount;
            private String type;
            private String reason;
        }
    }
}
