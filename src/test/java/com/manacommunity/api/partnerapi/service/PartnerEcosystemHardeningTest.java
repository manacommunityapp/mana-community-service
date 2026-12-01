package com.manacommunity.api.partnerapi.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.cfbos.integrations.controller.PaymentWebhookReconciliationController;
import com.manacommunity.api.cfbos.integrations.service.PaymentWebhookReconciliationService;
import com.manacommunity.api.partnerapi.entity.PartnerApiUsageDaily;
import com.manacommunity.api.partnerapi.entity.PartnerWebhookKey;
import com.manacommunity.api.partnerapi.repository.DeprecatedApiTelemetryRepository;
import com.manacommunity.api.partnerapi.repository.PartnerApiUsageDailyRepository;
import com.manacommunity.api.partnerapi.repository.PartnerWebhookKeyRepository;
import com.manacommunity.api.partnerapi.repository.WebhookNonceJournalRepository;
import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.webhook.entity.GatewayWebhookInbox;
import com.manacommunity.api.payments.webhook.repository.GatewayWebhookInboxRepository;
import com.manacommunity.api.payments.webhook.service.GatewayWebhookInboxService;
import com.manacommunity.api.payments.webhook.service.GatewayWebhookRetryScheduler;
import com.manacommunity.api.platform.audit.AuditJournalService;
import com.manacommunity.api.resilience.GatewayFailoverRouter;
import com.manacommunity.api.telephony.exotel.entity.ExotelCallSession;
import com.manacommunity.api.telephony.exotel.repository.ExotelCallSessionRepository;
import com.manacommunity.api.telephony.exotel.service.ExotelTelephonyService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PartnerEcosystemHardeningTest {

    @Mock private PartnerWebhookKeyRepository keyRepo;
    @Mock private WebhookNonceJournalRepository nonceRepo;
    @Mock private PartnerApiUsageDailyRepository usageRepo;
    @Mock private DeprecatedApiTelemetryRepository telemetryRepo;
    @Mock private GatewayWebhookInboxRepository inboxRepo;
    @Mock private ExotelCallSessionRepository exotelRepo;
    @Mock private PaymentWebhookReconciliationService reconciliationService;
    @Mock private CashfreePaymentService cashfreePaymentService;
    @Mock private RazorpayProperties razorpayProperties;
    @Mock private AuditJournalService auditJournalService;

    @Test
    @DisplayName("Enforces scopes, community boundaries, sandbox isolation, and persistent daily quotas")
    void shouldEnforceScopesQuotasAndSandboxIsolation() {
        PartnerWebhookKey sandboxKey = PartnerWebhookKey.builder()
                .id(1L).partnerId("BLINKIT").keyId("blinkit-k1")
                .secretHex("00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff")
                .status("ACTIVE").environment("SANDBOX").scopes("delivery:write")
                .dailyQuota(1).allowedCommunityIds("10,11").build();

        when(keyRepo.findByKeyId("blinkit-k1")).thenReturn(Optional.of(sandboxKey));
        PartnerApiUsageDaily usage = PartnerApiUsageDaily.builder()
                .partnerId("BLINKIT").usageDate(LocalDate.now(ZoneOffset.UTC))
                .requestCount(0L).rejectedCount(0L).build();
        when(usageRepo.findByPartnerIdAndUsageDate(eq("BLINKIT"), any())).thenReturn(Optional.of(usage));
        when(usageRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PartnerApiGovernanceService gov = new PartnerApiGovernanceService(keyRepo, usageRepo);

        // 1. SANDBOX key blocked on LIVE endpoint
        assertThatThrownBy(() -> gov.authorizeAndMeter("BLINKIT", "blinkit-k1", "delivery:write", 10L, false))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // 2. Wrong scope blocked
        assertThatThrownBy(() -> gov.authorizeAndMeter("BLINKIT", "blinkit-k1", "hardware:sync", 10L, true))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // 3. Disallowed community blocked
        assertThatThrownBy(() -> gov.authorizeAndMeter("BLINKIT", "blinkit-k1", "delivery:write", 99L, true))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // 4. Valid sandbox call consumes 1 quota
        var quota = gov.authorizeAndMeter("BLINKIT", "blinkit-k1", "delivery:write", 10L, true);
        assertThat(quota.dailyUsed()).isEqualTo(1);
        assertThat(quota.dailyRemaining()).isEqualTo(0);

        // 5. Next call exceeds daily quota (429)
        assertThatThrownBy(() -> gov.authorizeAndMeter("BLINKIT", "blinkit-k1", "delivery:write", 10L, true))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    @DisplayName("Rejects partner keys without an explicit tenant allowlist")
    void shouldFailClosedWhenPartnerKeyHasNoCommunityAllowlist() {
        PartnerWebhookKey key = PartnerWebhookKey.builder()
                .id(3L).partnerId("ZOMATO").keyId("zomato-unscoped")
                .secretHex("00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff")
                .status("ACTIVE").environment("LIVE").scopes("delivery:write")
                .dailyQuota(10).build();
        PartnerApiUsageDaily usage = PartnerApiUsageDaily.builder()
                .partnerId("ZOMATO").usageDate(LocalDate.now(ZoneOffset.UTC))
                .requestCount(0L).rejectedCount(0L).build();
        when(keyRepo.findByKeyId("zomato-unscoped")).thenReturn(Optional.of(key));
        when(usageRepo.findByPartnerIdAndUsageDate(eq("ZOMATO"), any())).thenReturn(Optional.of(usage));
        when(usageRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PartnerApiGovernanceService gov = new PartnerApiGovernanceService(keyRepo, usageRepo);

        assertThatThrownBy(() -> gov.authorizeAndMeter("ZOMATO", "zomato-unscoped", "delivery:write", 42L, false))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(e -> ((ResponseStatusException) e).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("Simulates sandbox webhook HMAC and verifies it cleanly with PartnerHmacKeyRotationService")
    @SuppressWarnings("unchecked")
    void shouldSimulateSandboxHmacAndVerifyRequest() {
        PartnerWebhookKey key = PartnerWebhookKey.builder()
                .id(2L).partnerId("ZOMATO").keyId("zomato-k1")
                .secretHex("00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff")
                .status("ACTIVE").environment("SANDBOX").scopes("*").dailyQuota(500).build();
        when(keyRepo.findByKeyId("zomato-k1")).thenReturn(Optional.of(key));
        when(nonceRepo.findByPartnerIdAndNonce(any(), any())).thenReturn(Optional.empty());
        when(nonceRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PartnerApiGovernanceService gov = new PartnerApiGovernanceService(keyRepo, usageRepo);
        Map<String, Object> sim = gov.simulateSandboxWebhook(
                "ZOMATO", "zomato-k1", "POST", "/api/v1/partners/delivery/notify", "{\"orderId\":\"ORD-9\"}");
        Map<String, String> headers = (Map<String, String>) sim.get("headers");

        PartnerHmacKeyRotationService hmacService = new PartnerHmacKeyRotationService(keyRepo, nonceRepo);
        hmacService.setAuditJournalService(auditJournalService);

        var verified = hmacService.verifyCanonicalRequest(
                headers.get("X-Partner-ID"),
                headers.get("X-Key-ID"),
                "POST",
                "/api/v1/partners/delivery/notify",
                headers.get("X-Timestamp"),
                headers.get("X-Nonce"),
                "{\"orderId\":\"ORD-9\"}",
                headers.get("X-Signature"),
                Instant.now());
        assertThat(verified.valid()).isTrue();
        assertThat(verified.statusCode()).isEqualTo("VERIFIED");

        // Revocation fails closed immediately
        when(keyRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        hmacService.revokeKeyImmediately("zomato-k1", "LEAKED_IN_LOG");
        var afterRevoke = hmacService.verifyCanonicalRequest(
                "ZOMATO", "zomato-k1", "POST", "/api/v1/partners/delivery/notify",
                headers.get("X-Timestamp"), "fresh-nonce-1", "{\"orderId\":\"ORD-9\"}",
                headers.get("X-Signature"), Instant.now());
        assertThat(afterRevoke.valid()).isFalse();
        assertThat(afterRevoke.statusCode()).isEqualTo("KEY_REVOKED");
    }

    @Test
    @DisplayName("ExotelTelephonyService initiates masked bridge call with failover and handles idempotent callbacks")
    void shouldRouteExotelCallAndHandleIdempotentStatusCallback() {
        when(exotelRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        ExotelTelephonyService service = new ExotelTelephonyService(exotelRepo);
        GatewayFailoverRouter router = new GatewayFailoverRouter();
        service.setFailoverRouter(router);

        ExotelCallSession session = service.initiateMaskedBridgeCall(10L, 200L, "+919800000001", "+919800000002", "+918041234567");
        assertThat(session.getCallSid()).startsWith("exo-");
        assertThat(session.getRoutingMode()).isEqualTo("IVR_PRIMARY");

        when(exotelRepo.findByCallSid(session.getCallSid())).thenReturn(Optional.of(session));
        ExotelCallSession updated = service.handleStatusCallback(Map.of(
                "CallSid", session.getCallSid(),
                "Status", "completed",
                "DialCallDuration", "47",
                "RecordingUrl", "https://recordings.exotel.com/123.mp3"
        ), null);
        assertThat(updated.getStatus()).isEqualTo("COMPLETED");
        assertThat(updated.getDurationSeconds()).isEqualTo(47);
    }

    @Test
    @DisplayName("Cashfree reconciliation webhook verifies HMAC, records durable inbox, and retries failed batches")
    void shouldProcessCashfreeWebhookWithHmacAndInboxRetry() throws Exception {
        CashfreeProperties cfProps = new CashfreeProperties();
        cfProps.setWebhookSecret("cf-secret-123");

        String ts = String.valueOf(Instant.now().toEpochMilli());
        String rawBody = "{\"event_id\":\"evt_cf_77\",\"type\":\"PAYMENT_SUCCESS_WEBHOOK\"}";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("cf-secret-123".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = Base64.getEncoder().encodeToString(mac.doFinal((ts + rawBody).getBytes(StandardCharsets.UTF_8)));

        GatewayWebhookInboxService inboxService = new GatewayWebhookInboxService(inboxRepo);
        when(inboxRepo.findByGatewayAndAccountIdAndEventId("CASHFREE", "DEFAULT", "evt_cf_77"))
                .thenReturn(Optional.empty());
        GatewayWebhookInbox savedRow = GatewayWebhookInbox.builder()
                .id(55L).gateway("CASHFREE").accountId("DEFAULT")
                .eventId("evt_cf_77").eventType("PAYMENT_SUCCESS_WEBHOOK").payload(rawBody).status("RECEIVED").build();
        when(inboxRepo.save(any())).thenReturn(savedRow);
        when(inboxRepo.findById(55L)).thenReturn(Optional.of(savedRow));
        doNothing().when(cashfreePaymentService).processWebhook(rawBody, sig, ts);

        PaymentWebhookReconciliationController controller = new PaymentWebhookReconciliationController(
                reconciliationService, razorpayProperties, new ObjectMapper());
        ReflectionTestUtils.setField(controller, "cashfreeProperties", cfProps);
        ReflectionTestUtils.setField(controller, "webhookInboxService", inboxService);
        ReflectionTestUtils.setField(controller, "cashfreePaymentService", cashfreePaymentService);

        var resp = controller.handleCashfree(rawBody, sig, ts);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().get("status")).isEqualTo("processed");
        assertThat(savedRow.getStatus()).isEqualTo("PROCESSED");

        // Retry scheduler test on a failed row
        GatewayWebhookInbox failedRow = GatewayWebhookInbox.builder()
                .id(88L).gateway("CASHFREE").accountId("DEFAULT").eventId("evt_cf_fail")
                .eventType("PAYMENT_SUCCESS_WEBHOOK").payload(rawBody).status("FAILED").retryCount(1).build();
        when(inboxRepo.findByStatusAndRetryCountLessThanOrderByReceivedAtAsc("FAILED", 5)).thenReturn(List.of(failedRow));
        when(inboxRepo.findById(88L)).thenReturn(Optional.of(failedRow));

        GatewayWebhookRetryScheduler retryScheduler = new GatewayWebhookRetryScheduler(inboxService, inboxRepo, new ObjectMapper());
        retryScheduler.setReconciliationService(reconciliationService);
        retryScheduler.setCashfreePaymentService(cashfreePaymentService);
        assertThat(retryScheduler.processFailedWebhooks()).isEqualTo(1);
        assertThat(failedRow.getStatus()).isEqualTo("PROCESSED");
        verify(cashfreePaymentService).processPreviouslyVerifiedWebhook(rawBody);
    }

    @Test
    @DisplayName("IntegrationHealthService reports UP cleanly and transitions to DEGRADED on open breakers or dead webhooks")
    void shouldAggregateIntegrationHealthAndDetectDegradation() {
        GatewayFailoverRouter router = new GatewayFailoverRouter();
        IntegrationHealthService healthService = new IntegrationHealthService(keyRepo, telemetryRepo, inboxRepo);
        healthService.setFailoverRouter(router);

        when(keyRepo.countByStatus("ACTIVE")).thenReturn(3L);
        when(keyRepo.countByStatus("ROTATING_GRACE")).thenReturn(1L);
        when(keyRepo.countByStatus("REVOKED")).thenReturn(0L);
        when(telemetryRepo.count()).thenReturn(2L);
        when(inboxRepo.countByStatus("RECEIVED")).thenReturn(0L);
        when(inboxRepo.countByStatus("FAILED")).thenReturn(0L);
        when(inboxRepo.countByStatus("DEAD")).thenReturn(0L).thenReturn(2L);

        assertThat(healthService.health().getStatus().getCode()).isEqualTo("UP");
        assertThat(healthService.health().getStatus().getCode()).isEqualTo("DOWN");
        assertThat(healthService.getFullHealthReport().get("overallStatus")).isEqualTo("DEGRADED");
    }
}
