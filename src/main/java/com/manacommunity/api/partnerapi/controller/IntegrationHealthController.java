package com.manacommunity.api.partnerapi.controller;

import com.manacommunity.api.partnerapi.service.IntegrationHealthService;
import com.manacommunity.api.payments.webhook.entity.GatewayWebhookInbox;
import com.manacommunity.api.payments.webhook.repository.GatewayWebhookInboxRepository;
import com.manacommunity.api.payments.webhook.service.GatewayWebhookRetryScheduler;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/integrations")
@RequiredArgsConstructor
@Tag(name = "Integration Health & Webhook Ops", description = "Integration health dashboard, circuit breakers, and webhook inbox retry/replay controls")
public class IntegrationHealthController {

    private final IntegrationHealthService healthService;
    private final GatewayWebhookInboxRepository webhookInboxRepo;

    @Autowired(required = false)
    private GatewayWebhookRetryScheduler retryScheduler;

    @GetMapping("/health")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    @Operation(summary = "Aggregated health report across gateways, breakers, partner keys, and webhooks")
    public ResponseEntity<Map<String, Object>> getIntegrationHealth() {
        return ResponseEntity.ok(healthService.getFullHealthReport());
    }

    @GetMapping("/webhooks/inbox")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    @Operation(summary = "Inspect webhook inbox rows filtered by status (RECEIVED, FAILED, DEAD, PROCESSED)")
    public ResponseEntity<List<GatewayWebhookInbox>> listWebhookInbox(
            @RequestParam(defaultValue = "FAILED") String status) {
        return ResponseEntity.ok(webhookInboxRepo.findByStatusOrderByReceivedAtAsc(status.trim().toUpperCase()));
    }

    @PostMapping("/webhooks/inbox/{id}/replay")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    @Operation(summary = "Manually replay a single failed or dead-letter webhook row")
    public ResponseEntity<Map<String, Object>> replayWebhook(@PathVariable Long id) {
        if (retryScheduler == null) return ResponseEntity.notFound().build();
        boolean replayed = retryScheduler.replayById(id);
        return ResponseEntity.ok(Map.of("id", id, "replayed", replayed));
    }

    @PostMapping("/webhooks/retry-failed")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    @Operation(summary = "Trigger immediate retry pass over eligible FAILED webhook inbox entries")
    public ResponseEntity<Map<String, Object>> retryFailedBatch() {
        if (retryScheduler == null) return ResponseEntity.notFound().build();
        int succeeded = retryScheduler.processFailedWebhooks();
        return ResponseEntity.ok(Map.of("retriedAndProcessed", succeeded));
    }
}
