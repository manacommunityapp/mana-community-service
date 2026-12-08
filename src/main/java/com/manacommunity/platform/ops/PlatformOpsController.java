package com.manacommunity.platform.ops;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import com.manacommunity.api.user.security.UserPrincipal;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/platform/ops")
@PreAuthorize("hasAnyRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class PlatformOpsController {

    private final PlatformOpsService service;

    @GetMapping("/snapshot")
    public ResponseEntity<PlatformOpsSnapshot> snapshot() {
        return ResponseEntity.ok(service.getSnapshot());
    }

    @GetMapping("/api-health")
    public ResponseEntity<PlatformOpsSnapshot.ApiHealthMetrics> apiHealth() {
        return ResponseEntity.ok(service.getApiHealth());
    }

    @GetMapping("/jobs")
    public ResponseEntity<PlatformOpsSnapshot.BackgroundJobStats> jobs() {
        return ResponseEntity.ok(service.getJobStats());
    }

    @GetMapping("/db-pool")
    public ResponseEntity<PlatformOpsSnapshot.DbPoolMetrics> dbPool() {
        return ResponseEntity.ok(service.getDbPool());
    }

    @GetMapping("/notifications")
    public ResponseEntity<PlatformOpsSnapshot.NotificationStats> notifications() {
        return ResponseEntity.ok(service.getNotificationStats());
    }

    @GetMapping("/payments")
    public ResponseEntity<PlatformOpsSnapshot.PaymentHealthStats> payments() {
        return ResponseEntity.ok(service.getPaymentHealth());
    }

    @GetMapping("/storage")
    public ResponseEntity<PlatformOpsSnapshot.StorageStats> storage() {
        return ResponseEntity.ok(service.getStorageStats());
    }

    @GetMapping({"/security", "/security/incidents"})
    public ResponseEntity<List<PlatformOpsSnapshot.SecurityIncidentSummary>> security(
            @RequestParam(defaultValue = "24") int hours) {
        return ResponseEntity.ok(service.getSecurityIncidents(hours));
    }

    @GetMapping("/tenants")
    public ResponseEntity<List<PlatformOpsSnapshot.TenantHealthSummary>> tenants() {
        return ResponseEntity.ok(service.getTenantHealth());
    }

    // ─── Alerts ─────────────────────────────────────────────────────────────

    @GetMapping("/alerts")
    public ResponseEntity<List<PlatformOpsSnapshot.AlertDto>> alerts() {
        return ResponseEntity.ok(service.getOpenAlerts());
    }

    @RequestMapping(value = "/alerts/{alertId}/resolve", method = {RequestMethod.POST, RequestMethod.PUT})
    public ResponseEntity<Void> resolveAlert(
            @PathVariable Long alertId,
            @RequestParam(required = false) Long resolvedBy,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long actorId = resolvedBy != null ? resolvedBy : (principal != null ? principal.getId() : 0L);
        service.resolveAlert(alertId, actorId);
        return ResponseEntity.ok().build();
    }

    // ─── Deploys ─────────────────────────────────────────────────────────────

    @GetMapping("/deploys")
    public ResponseEntity<List<PlatformOpsSnapshot.DeployEventDto>> deploys(
            @RequestParam(defaultValue = "10") int limit) {
        return ResponseEntity.ok(service.getRecentDeploys(limit));
    }

    @PostMapping("/deploys")
    public ResponseEntity<PlatformDeployEvent> recordDeploy(@RequestBody Map<String, String> body) {
        return ResponseEntity.ok(service.recordDeploy(
            body.get("service"), body.get("version"), body.getOrDefault("env", "PRODUCTION"),
            body.getOrDefault("status", "STARTED"), body.get("commitSha")));
    }

    // ─── Metrics History ────────────────────────────────────────────────────

    @GetMapping("/metrics/{type}/history")
    public ResponseEntity<List<PlatformMetricsHistory>> metricHistory(
            @PathVariable String type,
            @RequestParam(defaultValue = "24") int hours) {
        return ResponseEntity.ok(service.getMetricHistory(type, hours));
    }

    @GetMapping("/metrics/history")
    public ResponseEntity<List<PlatformMetricsHistory>> metricHistoryByQuery(
            @RequestParam String type,
            @RequestParam(defaultValue = "24") int hours) {
        return ResponseEntity.ok(service.getMetricHistory(type, hours));
    }

    @PostMapping("/metrics")
    public ResponseEntity<Void> recordMetric(@RequestBody Map<String, Object> body) {
        service.recordMetric(
            (String) body.get("type"),
            new BigDecimal(body.get("value").toString()),
            (String) body.getOrDefault("unit", ""));
        return ResponseEntity.ok().build();
    }
}
