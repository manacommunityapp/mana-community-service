package com.manacommunity.platform.observability;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Strictly SUPER_ADMIN read-only proxy to private observability backends
 * (Prometheus, Loki, Tempo). Keeps monitoring services off the public network
 * and restricts metric queries to an explicit allowlist.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/platform/observability")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class PlatformObservabilityProxyController {

    private static final Pattern TRACE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9-]{8,64}$");

    static final Map<String, String> ALLOWED_PROMQL_KEYS = Map.of(
            "up", "up",
            "http_5xx_rate", "sum by (service) (rate(http_server_requests_seconds_count{status=~\"5..\"}[5m]))",
            "http_p95_latency", "histogram_quantile(0.95, sum by (le, service) (rate(http_server_requests_seconds_bucket[5m])))",
            "hikari_active", "hikaricp_connections_active",
            "jvm_heap_used", "sum by (service) (jvm_memory_used_bytes{area=\"heap\"})",
            "redis_up", "redis_up"
    );

    @Value("${PROMETHEUS_BASE_URL:}")
    private String prometheusUrl;

    @Value("${LOKI_BASE_URL:}")
    private String lokiUrl;

    @Value("${TEMPO_BASE_URL:}")
    private String tempoUrl;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(1500))
            .build();

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("prometheusConfigured", isConfigured(prometheusUrl));
        status.put("lokiConfigured", isConfigured(lokiUrl));
        status.put("tempoConfigured", isConfigured(tempoUrl));
        status.put("allowedMetricKeys", ALLOWED_PROMQL_KEYS.keySet().stream().sorted().toList());
        return ResponseEntity.ok(status);
    }

    @GetMapping("/metrics")
    public ResponseEntity<Map<String, Object>> queryMetric(@RequestParam String metricKey) {
        String promql = ALLOWED_PROMQL_KEYS.get(metricKey);
        if (promql == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Unknown or disallowed metricKey.",
                    "allowedMetricKeys", ALLOWED_PROMQL_KEYS.keySet().stream().sorted().toList()
            ));
        }
        if (!isConfigured(prometheusUrl)) {
            return ResponseEntity.ok(Map.of(
                    "available", false,
                    "message", "PROMETHEUS_BASE_URL is not configured."
            ));
        }
        String target = trimSlash(prometheusUrl) + "/api/v1/query?query=" + URLEncoder.encode(promql, StandardCharsets.UTF_8);
        return fetchUpstream(target, "prometheus");
    }

    @GetMapping("/traces/{traceId}")
    public ResponseEntity<Map<String, Object>> getTrace(@PathVariable String traceId) {
        if (!isValidTraceId(traceId)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid traceId format."));
        }
        if (!isConfigured(tempoUrl)) {
            return ResponseEntity.ok(Map.of(
                    "available", false,
                    "message", "TEMPO_BASE_URL is not configured."
            ));
        }
        String target = trimSlash(tempoUrl) + "/api/traces/" + URLEncoder.encode(traceId, StandardCharsets.UTF_8);
        return fetchUpstream(target, "tempo");
    }

    static boolean isValidTraceId(String traceId) {
        return traceId != null && TRACE_ID_PATTERN.matcher(traceId).matches();
    }

    private ResponseEntity<Map<String, Object>> fetchUpstream(String url, String source) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(4))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 400) {
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of(
                        "available", false,
                        "source", source,
                        "upstreamStatus", resp.statusCode()
                ));
            }
            return ResponseEntity.ok(Map.of(
                    "available", true,
                    "source", source,
                    "payload", resp.body()
            ));
        } catch (Exception e) {
            log.debug("Observability proxy {} unreachable: {}", source, e.getMessage());
            return ResponseEntity.ok(Map.of(
                    "available", false,
                    "source", source,
                    "message", source + " unreachable: " + e.getMessage()
            ));
        }
    }

    private static boolean isConfigured(String url) {
        return url != null && !url.isBlank();
    }

    private static String trimSlash(String url) {
        return url.replaceAll("/+$", "");
    }
}
