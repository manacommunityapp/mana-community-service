package com.manacommunity.api.partnerapi.service;

import com.manacommunity.api.partnerapi.repository.DeprecatedApiTelemetryRepository;
import com.manacommunity.api.partnerapi.repository.PartnerWebhookKeyRepository;
import com.manacommunity.api.payments.webhook.repository.GatewayWebhookInboxRepository;
import com.manacommunity.api.resilience.GatewayCircuitBreaker;
import com.manacommunity.api.resilience.GatewayFailoverRouter;
import com.manacommunity.api.telephony.exotel.repository.ExotelCallSessionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregates live integration health across payment gateways, telephony IVR trunks,
 * partner key inventory, deprecated v1 hardware telemetry, and webhook retry/dead-letter queues.
 */
@Service("integrationsHealthIndicator")
@RequiredArgsConstructor
public class IntegrationHealthService implements HealthIndicator {

    private final PartnerWebhookKeyRepository partnerKeyRepo;
    private final DeprecatedApiTelemetryRepository telemetryRepo;
    private final GatewayWebhookInboxRepository webhookInboxRepo;

    @Autowired(required = false)
    private GatewayFailoverRouter failoverRouter;

    @Autowired(required = false)
    private ExotelCallSessionRepository exotelCallRepo;

    @Value("${app.razorpay.enabled:false}")
    private boolean razorpayEnabled;

    @Value("${app.cashfree.enabled:false}")
    private boolean cashfreeEnabled;

    @Value("${app.exotel.enabled:false}")
    private boolean exotelEnabled;

    @Value("${insurance.sandbox.enabled:false}")
    private boolean insuranceSandboxEnabled;

    public void setFailoverRouter(GatewayFailoverRouter failoverRouter) {
        this.failoverRouter = failoverRouter;
    }

    @Override
    public Health health() {
        Map<String, Object> report = getFullHealthReport();
        String overall = String.valueOf(report.getOrDefault("overallStatus", "UP"));
        Health.Builder builder = "DEGRADED".equals(overall) ? Health.down() : Health.up();
        return builder.withDetails(report).build();
    }

    public Map<String, Object> getFullHealthReport() {
        long activeKeys = partnerKeyRepo.countByStatus("ACTIVE");
        long rotatingKeys = partnerKeyRepo.countByStatus("ROTATING_GRACE");
        long revokedKeys = partnerKeyRepo.countByStatus("REVOKED");
        long v1Laggards = telemetryRepo.count();

        long webhooksReceived = webhookInboxRepo.countByStatus("RECEIVED");
        long webhooksFailed = webhookInboxRepo.countByStatus("FAILED");
        long webhooksDead = webhookInboxRepo.countByStatus("DEAD");

        Map<String, String> breakers = new LinkedHashMap<>();
        boolean anyBreakerOpen = false;
        if (failoverRouter != null) {
            for (String provider : List.of("RAZORPAY", "CASHFREE", "IVR_PRIMARY", "IVR_SECONDARY")) {
                GatewayCircuitBreaker cb = failoverRouter.getBreaker(provider);
                String state = cb.getState().name();
                breakers.put(provider, state);
                if ("OPEN".equals(state)) {
                    anyBreakerOpen = true;
                }
            }
        }

        String overallStatus = (anyBreakerOpen || webhooksDead > 0) ? "DEGRADED" : "UP";

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("overallStatus", overallStatus);
        report.put("checkedAt", Instant.now().toString());
        report.put("gateways", Map.of(
                "razorpayEnabled", razorpayEnabled,
                "cashfreeEnabled", cashfreeEnabled,
                "exotelEnabled", exotelEnabled,
                "insuranceSandboxEnabled", insuranceSandboxEnabled
        ));
        report.put("circuitBreakers", breakers);
        report.put("partnerKeys", Map.of(
                "active", activeKeys,
                "rotatingGrace", rotatingKeys,
                "revoked", revokedKeys
        ));
        report.put("webhooksInbox", Map.of(
                "receivedPending", webhooksReceived,
                "failedRetrying", webhooksFailed,
                "deadLetter", webhooksDead
        ));
        report.put("hardwareDeprecation", Map.of(
                "v1LaggardControllers", v1Laggards
        ));
        if (exotelCallRepo != null) {
            report.put("telephony", Map.of(
                    "exotelCompletedCalls", exotelCallRepo.countByStatus("COMPLETED"),
                    "exotelDegradedFallbacks", exotelCallRepo.countByStatus("DEGRADED_PUSH_SMS_FALLBACK")
            ));
        }
        return report;
    }
}
