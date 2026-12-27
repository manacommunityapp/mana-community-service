package com.manacommunity.api.ops.controller;

import com.manacommunity.api.ops.OpsMetricsCollector;
import com.manacommunity.api.ops.dto.OpsDashboardDtos.*;
import com.manacommunity.api.ops.service.PlatformOpsService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/ops")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class PlatformOpsController {

    private final PlatformOpsService platformOpsService;
    private final OpsMetricsCollector metricsCollector;

    @GetMapping("/overview")
    public ResponseEntity<PlatformOpsOverviewDto> getOverview() {
        return ResponseEntity.ok(platformOpsService.getPlatformOverview());
    }

    @GetMapping("/services")
    public ResponseEntity<List<ServiceHealthDto>> getServices() {
        return ResponseEntity.ok(platformOpsService.probeAllServices());
    }

    @GetMapping("/failures")
    public ResponseEntity<List<FailedRequestDto>> getRecentFailures() {
        return ResponseEntity.ok(metricsCollector.getRecentFailures());
    }

    @GetMapping("/queues")
    public ResponseEntity<List<QueueLagDto>> getQueueLags() {
        return ResponseEntity.ok(platformOpsService.collectQueueLags());
    }

    @GetMapping("/migrations")
    public ResponseEntity<List<MigrationStatusDto>> getMigrations() {
        return ResponseEntity.ok(platformOpsService.collectMigrationStatuses());
    }

    @PostMapping("/incidents/{id}/acknowledge")
    public ResponseEntity<Map<String, Object>> acknowledgeIncident(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        String username = principal != null ? principal.getUsername() : "super-admin";
        boolean acknowledged = platformOpsService.acknowledgeIncident(id, username);
        return ResponseEntity.ok(Map.of("incidentId", id, "acknowledged", acknowledged, "by", username));
    }

    @PostMapping("/probe")
    public ResponseEntity<List<ServiceHealthDto>> triggerProbeNow() {
        return ResponseEntity.ok(platformOpsService.probeAllServices());
    }
}