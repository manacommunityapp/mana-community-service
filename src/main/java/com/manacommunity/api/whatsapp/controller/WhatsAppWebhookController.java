package com.manacommunity.api.whatsapp.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.notification.orchestrator.NotificationAuditLogRepository;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.DeliveryStatus;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationChannel;
import com.manacommunity.api.notification.orchestrator.WhatsAppDeliveryLogRepository;
import com.manacommunity.api.whatsapp.model.WhatsAppOutboundMessage;
import com.manacommunity.api.whatsapp.model.WhatsAppWebhookPayload;
import com.manacommunity.api.whatsapp.service.GateApprovalStateMachine;
import com.manacommunity.api.whatsapp.service.GateApprovalStateMachine.ApprovalChannel;
import com.manacommunity.api.whatsapp.service.GateApprovalStateMachine.ApprovalResolutionResult;
import com.manacommunity.api.whatsapp.service.WhatsAppConversationalBotEngine;
import com.manacommunity.api.whatsapp.service.WhatsAppIdempotencyService;
import com.manacommunity.api.whatsapp.service.WhatsAppSignatureVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Ingestion controller for Meta WhatsApp Cloud API webhooks.
 * Implements HMAC signature checking, idempotency deduplication,
 * and routes to either Gate Approval state machine or Conversational Billing Bot.
 */
@RestController
@RequestMapping("/api/v1/whatsapp")
@RequiredArgsConstructor
@Slf4j
public class WhatsAppWebhookController {

    private final WhatsAppSignatureVerifier signatureVerifier;
    private final WhatsAppIdempotencyService idempotencyService;
    private final GateApprovalStateMachine gateApprovalStateMachine;
    private final WhatsAppConversationalBotEngine conversationalBotEngine;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private WhatsAppDeliveryLogRepository deliveryLogRepository;

    @Autowired(required = false)
    private NotificationAuditLogRepository auditLogRepository;

    public void setDeliveryLogRepository(WhatsAppDeliveryLogRepository deliveryLogRepository) {
        this.deliveryLogRepository = deliveryLogRepository;
    }

    public void setAuditLogRepository(NotificationAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    /**
     * Webhook verification challenge from Meta.
     */
    @GetMapping("/webhook")
    public ResponseEntity<String> verifyWebhook(
            @RequestParam("hub.mode") String mode,
            @RequestParam("hub.verify_token") String token,
            @RequestParam("hub.challenge") String challenge) {

        if (signatureVerifier.verifyChallenge(mode, token)) {
            log.info("Meta WhatsApp webhook challenge verified successfully.");
            return ResponseEntity.ok(challenge);
        }
        log.warn("Meta WhatsApp webhook challenge verification failed. Token mismatch.");
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body("Verification token mismatch");
    }

    /**
     * Inbound event webhook handler.
     */
    @PostMapping("/webhook")
    public ResponseEntity<String> handleIncomingWebhook(
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody String rawPayload) {

        // 1. Signature Verification
        if (!signatureVerifier.verifySignature(rawPayload, signature)) {
            log.error("Rejecting WhatsApp webhook: Invalid HMAC-SHA256 signature.");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid signature");
        }

        try {
            WhatsAppWebhookPayload payload = objectMapper.readValue(rawPayload, WhatsAppWebhookPayload.class);
            if (payload == null || payload.getEntry() == null) {
                return ResponseEntity.ok("EVENT_RECEIVED");
            }

            for (WhatsAppWebhookPayload.Entry entry : payload.getEntry()) {
                if (entry.getChanges() == null) continue;

                for (WhatsAppWebhookPayload.Change change : entry.getChanges()) {
                    if (change.getValue() == null) continue;
                    if (change.getValue().getMessages() != null) {
                        for (WhatsAppWebhookPayload.Message msg : change.getValue().getMessages()) {
                            processMessage(msg);
                        }
                    }
                    if (change.getValue().getStatuses() != null) {
                        for (WhatsAppWebhookPayload.Status st : change.getValue().getStatuses()) {
                            processDeliveryStatus(st);
                        }
                    }
                }
            }

            // Always return 200 OK within 3s to satisfy Meta Cloud API SLA
            return ResponseEntity.ok("EVENT_RECEIVED");
        } catch (Exception ex) {
            log.error("Error processing WhatsApp webhook payload: {}", ex.getMessage(), ex);
            return ResponseEntity.ok("EVENT_RECEIVED"); // Acknowledge to prevent retry loops on malformed JSON
        }
    }

    private void processMessage(WhatsAppWebhookPayload.Message msg) {
        String messageId = msg.getId();

        // 2. Meta at-least-once deduplication check
        if (!idempotencyService.acquireLock(messageId, Duration.ofHours(24))) {
            log.info("Ignoring duplicate WhatsApp webhook message [{}]", messageId);
            return;
        }

        String senderPhone = msg.getFrom();

        // Check if interactive button reply
        if ("interactive".equals(msg.getType()) && msg.getInteractive() != null &&
                msg.getInteractive().getButtonReply() != null) {

            String buttonId = msg.getInteractive().getButtonReply().getId();
            log.info("Received WhatsApp interactive button reply: [{}] from [{}]", buttonId, senderPhone);

            // Gate Visitor Approval Flow: "APPROVE:{entryId}" or "DENY:{entryId}"
            if (buttonId.startsWith("APPROVE:") || buttonId.startsWith("DENY:")) {
                String[] parts = buttonId.split(":", 2);
                String decision = parts[0];
                String entryId = parts[1];

                ApprovalResolutionResult result = gateApprovalStateMachine.submitDecision(
                        entryId,
                        decision,
                        senderPhone,
                        ApprovalChannel.WHATSAPP_QUICK_REPLY
                );
                idempotencyService.cacheResult(messageId, result);
                return;
            }

            // Conversational Bot button reply (e.g., "PAID_CHECK:{invId}")
            WhatsAppOutboundMessage botReply = conversationalBotEngine.processInboundMessage(
                    senderPhone, null, buttonId
            );
            idempotencyService.cacheResult(messageId, botReply);
            return;
        }

        // Standard text message routing
        if (msg.getText() != null) {
            String text = msg.getText().getBody();
            WhatsAppOutboundMessage botReply = conversationalBotEngine.processInboundMessage(
                    senderPhone, text, null
            );
            idempotencyService.cacheResult(messageId, botReply);
        }
    }

    private void processDeliveryStatus(WhatsAppWebhookPayload.Status st) {
        if (st == null || st.getId() == null || st.getId().isBlank() || st.getStatus() == null) {
            return;
        }
        String normalized = st.getStatus().trim().toLowerCase();
        String dedupeKey = "wa_status:" + st.getId() + ":" + normalized;
        if (!idempotencyService.acquireLock(dedupeKey, Duration.ofHours(24))) {
            return;
        }

        String errorDetail = null;
        if (st.getErrors() != null && !st.getErrors().isEmpty()) {
            WhatsAppWebhookPayload.StatusError err = st.getErrors().get(0);
            errorDetail = ((err.getCode() != null ? "code=" + err.getCode() + " " : "")
                    + (err.getTitle() != null ? err.getTitle() + " " : "")
                    + (err.getMessage() != null ? err.getMessage() : "")).trim();
        }

        if (deliveryLogRepository != null) {
            final String finalErr = errorDetail;
            deliveryLogRepository.findFirstByProviderMessageIdOrderByIdDesc(st.getId()).ifPresent(waLog -> {
                switch (normalized) {
                    case "sent" -> {
                        if (!"DELIVERED".equals(waLog.getStatus()) && !"READ".equals(waLog.getStatus())) {
                            waLog.setStatus("ACCEPTED");
                        }
                    }
                    case "delivered" -> {
                        if (!"READ".equals(waLog.getStatus())) {
                            waLog.setStatus("DELIVERED");
                        }
                        waLog.setErrorMessage(null);
                    }
                    case "read" -> {
                        waLog.setStatus("READ");
                        waLog.setErrorMessage(null);
                    }
                    case "failed" -> {
                        waLog.setStatus("FAILED");
                        if (finalErr != null && !finalErr.isBlank()) {
                            waLog.setErrorMessage(finalErr);
                        }
                    }
                    default -> {}
                }
                deliveryLogRepository.save(waLog);
            });
        }

        if (auditLogRepository != null) {
            for (var audit : auditLogRepository.findByProviderMessageId(st.getId())) {
                if (audit.getChannel() != NotificationChannel.WHATSAPP) continue;
                switch (normalized) {
                    case "sent" -> {
                        if (audit.getStatus() != DeliveryStatus.DELIVERED && audit.getStatus() != DeliveryStatus.READ) {
                            audit.setStatus(DeliveryStatus.ACCEPTED);
                            audit.setErrorReason("Sent via Meta network (awaiting device delivery receipt)");
                        }
                    }
                    case "delivered" -> {
                        if (audit.getStatus() != DeliveryStatus.READ) {
                            audit.setStatus(DeliveryStatus.DELIVERED);
                        }
                        if (audit.getDeliveredAt() == null) {
                            audit.setDeliveredAt(LocalDateTime.now());
                        }
                        audit.setErrorReason(null);
                    }
                    case "read" -> {
                        audit.setStatus(DeliveryStatus.READ);
                        if (audit.getDeliveredAt() == null) {
                            audit.setDeliveredAt(LocalDateTime.now());
                        }
                        audit.setErrorReason(null);
                    }
                    case "failed" -> {
                        audit.setStatus(DeliveryStatus.FAILED);
                        audit.setErrorReason(errorDetail != null && !errorDetail.isBlank()
                                ? errorDetail : "WhatsApp delivery failed");
                    }
                    default -> {}
                }
                auditLogRepository.save(audit);
            }
        }
    }
}
