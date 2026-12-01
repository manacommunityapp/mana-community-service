package com.manacommunity.api.release.service;

import com.manacommunity.api.opsresilience.service.BlamelessPostmortemService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * 24/7 Synthetic Canary Probe & Automated Latency Budget Gatekeeper:
 * Runs every 60 seconds in production to execute configured HTTP/health probes,
 * dispatch Slack/PagerDuty webhooks on breach, and auto-open blameless
 * post-mortem records after repeated consecutive failures.
 */
@Service
@Slf4j
public class SyntheticCanaryMonitorService {

    public static final long COLD_LAUNCH_BUDGET_MS = 800L;
    public static final long QR_DECODE_BUDGET_MS = 50L;
    public static final long VISITOR_APPROVAL_P99_BUDGET_MS = 250L;
    public static final long TYPEAHEAD_SEARCH_BUDGET_MS = 50L;
    public static final long SYNTHETIC_PROBE_ROUNDTRIP_BUDGET_MS = 500L;

    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final List<String> dispatchedAlerts = new CopyOnWriteArrayList<>();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    @Value("${app.synthetic.gate-probe-url:}")
    private String gateProbeUrl = "";

    @Value("${app.synthetic.push-probe-url:}")
    private String pushProbeUrl = "";

    @Value("${app.synthetic.webhook-probe-url:}")
    private String webhookProbeUrl = "";

    @Value("${app.alerts.slack-webhook-url:}")
    private String slackWebhookUrl = "";

    @Value("${app.alerts.pagerduty-routing-key:}")
    private String pagerDutyRoutingKey = "";

    @Value("${app.alerts.postmortem-auto-open-threshold:3}")
    private int postmortemAutoOpenThreshold = 3;

    @Autowired(required = false)
    private BlamelessPostmortemService postmortemService;

    public record LatencyBudgetReport(
            boolean withinBudget,
            long coldLaunchMs,
            long qrDecodeMs,
            long visitorApprovalP99Ms,
            long typeaheadMs,
            List<String> violations
    ) {}

    public record SyntheticProbeResult(
            Instant executedAt,
            boolean healthy,
            boolean gateCheckinOk,
            boolean pushDeliveryOk,
            boolean webhookRoundTripOk,
            long totalRoundTripMs,
            int consecutiveFailures,
            String alertDispatched
    ) {}

    public LatencyBudgetReport evaluateLatencyBudgets(
            long coldLaunchMs,
            long qrDecodeMs,
            long visitorApprovalP99Ms,
            long typeaheadMs
    ) {
        List<String> violations = new ArrayList<>();
        if (coldLaunchMs > COLD_LAUNCH_BUDGET_MS) {
            violations.add("Cold launch " + coldLaunchMs + "ms > " + COLD_LAUNCH_BUDGET_MS + "ms");
        }
        if (qrDecodeMs > QR_DECODE_BUDGET_MS) {
            violations.add("QR decode " + qrDecodeMs + "ms > " + QR_DECODE_BUDGET_MS + "ms");
        }
        if (visitorApprovalP99Ms > VISITOR_APPROVAL_P99_BUDGET_MS) {
            violations.add("Visitor approval p99 " + visitorApprovalP99Ms + "ms > " + VISITOR_APPROVAL_P99_BUDGET_MS + "ms");
        }
        if (typeaheadMs > TYPEAHEAD_SEARCH_BUDGET_MS) {
            violations.add("Typeahead search " + typeaheadMs + "ms > " + TYPEAHEAD_SEARCH_BUDGET_MS + "ms");
        }
        return new LatencyBudgetReport(
                violations.isEmpty(), coldLaunchMs, qrDecodeMs, visitorApprovalP99Ms, typeaheadMs, List.copyOf(violations));
    }

    @Scheduled(fixedRateString = "${app.synthetic.probe-interval-ms:60000}")
    public void runScheduledCanaryProbe() {
        executeSyntheticCanaryProbe(
                () -> probeHttpOrDefault(gateProbeUrl),
                () -> probeHttpOrDefault(pushProbeUrl),
                () -> probeHttpOrDefault(webhookProbeUrl),
                SYNTHETIC_PROBE_ROUNDTRIP_BUDGET_MS
        );
    }

    public SyntheticProbeResult executeSyntheticCanaryProbe(
            BooleanSupplier gateCheckinProbe,
            BooleanSupplier pushDispatchProbe,
            BooleanSupplier webhookRoundTripProbe,
            long slaBudgetMs
    ) {
        long t0 = System.nanoTime();
        boolean gateOk = safeRun(gateCheckinProbe);
        boolean pushOk = safeRun(pushDispatchProbe);
        boolean webhookOk = safeRun(webhookRoundTripProbe);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

        boolean withinSla = elapsedMs <= (slaBudgetMs > 0 ? slaBudgetMs : SYNTHETIC_PROBE_ROUNDTRIP_BUDGET_MS);
        boolean healthy = gateOk && pushOk && webhookOk && withinSla;

        String alert = null;
        int failures;
        if (healthy) {
            consecutiveFailures.set(0);
            failures = 0;
        } else {
            failures = consecutiveFailures.incrementAndGet();
            alert = String.format(
                    "ONCALL_ALERT [PagerDuty+Slack#ops] Synthetic probe failed (#%d): gate=%s, push=%s, webhook=%s, rtt=%dms",
                    failures, gateOk, pushOk, webhookOk, elapsedMs);
            dispatchedAlerts.add(alert);
            log.error(alert);
            dispatchExternalAlertWebhooks(alert, failures);
            if (failures == postmortemAutoOpenThreshold && postmortemService != null) {
                try {
                    postmortemService.openPostmortem(
                            "INC-SYN-" + Instant.now().getEpochSecond(),
                            "Synthetic Canary Probe Consecutive Breach (" + failures + "x)",
                            "SEV1",
                            100.0,
                            "SYNTHETIC_CANARY_MONITOR",
                            alert,
                            Instant.now()
                    );
                } catch (Exception ex) {
                    log.warn("Auto-opening postmortem failed: {}", ex.getMessage());
                }
            }
        }

        return new SyntheticProbeResult(
                Instant.now(), healthy, gateOk, pushOk, webhookOk, elapsedMs, failures, alert);
    }

    public List<String> getDispatchedAlerts() {
        return List.copyOf(dispatchedAlerts);
    }

    private boolean probeHttpOrDefault(String url) {
        if (url == null || url.isBlank()) {
            return true;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
            return resp.statusCode() >= 200 && resp.statusCode() < 400;
        } catch (Exception ex) {
            log.warn("Synthetic HTTP probe failed for {}: {}", url, ex.getMessage());
            return false;
        }
    }

    private void dispatchExternalAlertWebhooks(String alertMessage, int failureCount) {
        String safeMsg = alertMessage.replace("\"", "'");
        if (slackWebhookUrl != null && !slackWebhookUrl.isBlank()) {
            postJsonQuietly(slackWebhookUrl, "{\"text\":\"" + safeMsg + "\"}");
        }
        if (pagerDutyRoutingKey != null && !pagerDutyRoutingKey.isBlank()) {
            String pdPayload = String.format(
                    "{\"routing_key\":\"%s\",\"event_action\":\"trigger\",\"payload\":{\"summary\":\"%s\",\"severity\":\"%s\",\"source\":\"mana-synthetic-canary\"}}",
                    pagerDutyRoutingKey.replace("\"", ""),
                    safeMsg,
                    failureCount >= postmortemAutoOpenThreshold ? "critical" : "error"
            );
            postJsonQuietly("https://events.pagerduty.com/v2/enqueue", pdPayload);
        }
    }

    private void postJsonQuietly(String url, String jsonBody) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();
            httpClient.send(req, HttpResponse.BodyHandlers.discarding());
        } catch (Exception ex) {
            log.warn("Failed to dispatch external alert webhook to {}: {}", url, ex.getMessage());
        }
    }

    private boolean safeRun(BooleanSupplier supplier) {
        try {
            return supplier != null && supplier.getAsBoolean();
        } catch (Exception ex) {
            log.warn("Synthetic probe stage threw exception: {}", ex.getMessage());
            return false;
        }
    }
}
