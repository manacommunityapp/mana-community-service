package com.manacommunity.api.cfbos.integrations.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.cfbos.integrations.service.PaymentWebhookReconciliationService;
import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.webhook.entity.GatewayWebhookInbox;
import com.manacommunity.api.payments.webhook.service.GatewayWebhookInboxService;
import com.razorpay.Utils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;

@Slf4j
// NOTE: This controller handles inbound payment gateway webhooks.
// Authenticity is verified using each gateway's signed raw webhook body. Production
// deployments should also restrict access to known PG IP ranges at the WAF/load-balancer/firewall level
// (e.g. Razorpay: 15.206.33.56/32, 13.235.210.230/32; Stripe: 3.18.12.63/32 etc.)
@RestController
@RequestMapping({"/api/finance/webhooks", "/api/payments/webhooks", "/api/v1/payments/webhooks"})
@RequiredArgsConstructor
public class PaymentWebhookReconciliationController {

    private final PaymentWebhookReconciliationService webhookService;
    private final RazorpayProperties razorpayProperties;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private CashfreeProperties cashfreeProperties;

    @Autowired(required = false)
    private CashfreePaymentService cashfreePaymentService;

    @Autowired(required = false)
    private GatewayWebhookInboxService webhookInboxService;

    @PostMapping("/cashfree")
    public ResponseEntity<Map<String, String>> handleCashfree(
            @RequestBody String rawPayload,
            @RequestHeader(value = "x-webhook-signature", required = false) String signature,
            @RequestHeader(value = "x-webhook-timestamp", required = false) String timestamp) {
        if (signature == null || signature.isBlank()) {
            log.warn("[WEBHOOK][CASHFREE] Missing x-webhook-signature — rejecting request");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Missing signature"));
        }
        String secret = cashfreeProperties != null ? cashfreeProperties.getWebhookSecret() : null;
        if (secret == null || secret.isBlank()) {
            log.error("[WEBHOOK][CASHFREE] Webhook secret not configured — failing closed");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Cashfree webhook secret not configured"));
        }
        if (cashfreePaymentService == null) {
            log.error("[WEBHOOK][CASHFREE] Payment processor is disabled — failing closed");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Cashfree payment processing is unavailable"));
        }
        if (!verifyCashfreeHmac(rawPayload, signature, timestamp, secret)) {
            log.warn("[WEBHOOK][CASHFREE] HMAC signature mismatch");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid Cashfree webhook signature"));
        }

        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventId = payload.containsKey("event_id")
                    ? String.valueOf(payload.get("event_id"))
                    : ("cf-" + Integer.toHexString(rawPayload.hashCode()));
            String eventType = String.valueOf(payload.getOrDefault("type", "PAYMENT_SUCCESS_WEBHOOK"));
            GatewayWebhookInbox inbox = null;
            if (webhookInboxService != null) {
                inbox = webhookInboxService.receive("CASHFREE", "DEFAULT", eventId, eventType, rawPayload);
                if ("PROCESSED".equalsIgnoreCase(inbox.getStatus())) {
                    return ResponseEntity.ok(Map.of("status", "duplicate_ignored", "eventId", eventId));
                }
            }
            try {
                cashfreePaymentService.processWebhook(rawPayload, signature, timestamp);
                if (webhookInboxService != null && inbox != null) {
                    webhookInboxService.completeProcessing(inbox.getId(), true, null);
                }
                return ResponseEntity.ok(Map.of("status", "processed", "eventId", eventId));
            } catch (Exception dispatchEx) {
                if (webhookInboxService != null && inbox != null) {
                    webhookInboxService.completeProcessing(inbox.getId(), false, dispatchEx.getMessage());
                }
                throw dispatchEx;
            }
        } catch (Exception e) {
            log.error("[WEBHOOK][CASHFREE] Failed processing webhook: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Processing error"));
        }
    }

    private boolean verifyCashfreeHmac(String rawPayload, String signature, String timestamp, String secret) {
        if (timestamp == null || timestamp.isBlank()) return false;
        try {
            String signedPayload = timestamp.trim() + (rawPayload != null ? rawPayload : "");
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = Base64.getEncoder().encodeToString(mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    signature.trim().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            return false;
        }
    }

    @PostMapping("/razorpay")
    public ResponseEntity<Map<String, String>> handleRazorpay(
            @RequestBody String rawPayload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {
        // Validate HMAC-SHA256 signature before trusting any payload content.
        if (signature == null || signature.isBlank()) {
            log.warn("[WEBHOOK][RAZORPAY] Missing X-Razorpay-Signature — rejecting request");
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Missing signature"));
        }
        try {
            boolean valid = Utils.verifyWebhookSignature(rawPayload, signature,
                    razorpayProperties.getWebhookSecret());
            if (!valid) {
                log.warn("[WEBHOOK][RAZORPAY] Signature verification failed — rejecting request");
                return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(Map.of("error", "Invalid signature"));
            }
        } catch (Exception e) {
            log.error("[WEBHOOK][RAZORPAY] Signature verification threw: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Signature verification error"));
        }

        try {
            Map<String, Object> payload = objectMapper.readValue(rawPayload,
                    new TypeReference<Map<String, Object>>() {});
            webhookService.processRazorpayWebhook(payload, signature);
        } catch (Exception e) {
            log.error("[WEBHOOK][RAZORPAY] Failed to parse or process payload: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Processing error"));
        }
        return ResponseEntity.ok(Map.of("status", "processed"));
    }

    @PostMapping("/stripe")
    public ResponseEntity<Map<String, String>> handleStripe(
            @RequestBody String rawPayload,
            @RequestHeader(value = "Stripe-Signature", required = false) String signature) {
        // Handler is not implemented and signature is not verified: never acknowledge as processed.
        log.error("[WEBHOOK][STRIPE] Handler not implemented - rejecting with 501");
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                .body(Map.of("error", "Stripe webhook processing not implemented"));
    }
}
