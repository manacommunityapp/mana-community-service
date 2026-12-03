package com.manacommunity.api.iot.mesh.controller;

import com.manacommunity.api.iot.mesh.dto.IoTMeshDtos.*;
import com.manacommunity.api.iot.mesh.entity.IoTSensor;
import com.manacommunity.api.iot.mesh.entity.SensorAlertConfig;
import com.manacommunity.api.iot.mesh.entity.SensorAnomalyEvent;
import com.manacommunity.api.iot.mesh.service.IoTMeshService;
import com.manacommunity.api.platform.web.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import com.manacommunity.api.rbac.service.CrossSocietyTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/iot")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class IoTMeshController {

    private final IoTMeshService iotService;
    private final CrossSocietyTenantGuard tenantGuard;

    // ── Sensor registry ───────────────────────────────────────────────────

    @GetMapping("/sensors")
    public ResponseEntity<ApiResponse<List<IoTSensor>>> getSensors(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) String type) {
        Long cid = resolveCommunity(principal, communityId);
        return ResponseEntity.ok(ApiResponse.ok(iotService.getSensors(cid, type)));
    }

    @PostMapping("/sensors")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FM','MANAGER')")
    public ResponseEntity<ApiResponse<IoTSensor>> registerSensor(
            @RequestBody RegisterSensorRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(iotService.registerSensor(req)));
    }

    @PutMapping("/sensors/{sensorId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FM','MANAGER')")
    public ResponseEntity<ApiResponse<IoTSensor>> updateSensor(
            @PathVariable Long sensorId,
            @RequestBody RegisterSensorRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(iotService.updateSensor(sensorId, req)));
    }

    // ── Telemetry ─────────────────────────────────────────────────────────

    @PostMapping("/sensors/{sensorId}/reading")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FM','GATE_DEVICE','MANAGER')")
    public ResponseEntity<ApiResponse<TelemetryPoint>> ingestReading(
            @PathVariable Long sensorId,
            @RequestBody IngestReadingRequest req) {
        TelemetryPoint point = iotService.ingestReading(sensorId, req.value(), req.readingAt(), req.quality());
        return ResponseEntity.ok(ApiResponse.ok(point));
    }

    @PostMapping("/sensors/{sensorId}/poll")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FM','MANAGER')")
    public ResponseEntity<ApiResponse<BigDecimal>> pollSensor(@PathVariable Long sensorId) {
        return ResponseEntity.ok(ApiResponse.ok(iotService.pollSensor(sensorId)));
    }

    @GetMapping("/sensors/{sensorId}/trend")
    public ResponseEntity<ApiResponse<List<TelemetryPoint>>> getTrend(
            @PathVariable Long sensorId,
            @RequestParam(defaultValue = "24") int hours) {
        return ResponseEntity.ok(ApiResponse.ok(iotService.getTelemetryTrend(sensorId, hours)));
    }

    @GetMapping("/sensors/{sensorId}/aggregates")
    public ResponseEntity<ApiResponse<List<DailyAggregate>>> getAggregates(
            @PathVariable Long sensorId,
            @RequestParam(defaultValue = "30") int days) {
        return ResponseEntity.ok(ApiResponse.ok(iotService.getDailyAggregates(sensorId, days)));
    }

    // ── Alert configs ─────────────────────────────────────────────────────

    @PostMapping("/sensors/{sensorId}/alert-configs")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FM','MANAGER')")
    public ResponseEntity<ApiResponse<SensorAlertConfig>> configureAlert(
            @PathVariable Long sensorId,
            @RequestBody AlertConfigRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(iotService.configureAlert(sensorId, req)));
    }

    // ── Anomaly management ────────────────────────────────────────────────

    @GetMapping("/anomalies")
    public ResponseEntity<ApiResponse<List<SensorAnomalyEvent>>> getActiveAnomalies(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        Long cid = resolveCommunity(principal, communityId);
        return ResponseEntity.ok(ApiResponse.ok(iotService.getActiveAnomalies(cid)));
    }

    @RequestMapping(value = "/anomalies/{anomalyId}/resolve", method = {RequestMethod.PUT, RequestMethod.POST})
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FM','MANAGER')")
    public ResponseEntity<ApiResponse<SensorAnomalyEvent>> resolveAnomaly(
            @PathVariable Long anomalyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return ResponseEntity.ok(ApiResponse.ok(iotService.resolveAnomaly(anomalyId, principal.getId())));
    }

    // ── Emergency ─────────────────────────────────────────────────────────

    @PostMapping("/emergency")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FM','MANAGER','GUARD')")
    public ResponseEntity<ApiResponse<Void>> broadcastEmergency(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestBody EmergencyBroadcastRequest req) {
        Long cid = resolveCommunity(principal, communityId);
        iotService.broadcastEmergency(cid, req.message(), req.severity());
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    private Long resolveCommunity(UserPrincipal principal, Long requestedCommunityId) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        if (requestedCommunityId != null) {
            tenantGuard.assertMatchesActiveTenant(requestedCommunityId);
        }
        Long active = principal.getCommunityId();
        boolean isSuper = principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        if (!isSuper && requestedCommunityId != null && active != null && !active.equals(requestedCommunityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Cross-community IoT access denied");
        }
        Long resolved = isSuper && requestedCommunityId != null ? requestedCommunityId : active;
        if (resolved == null) {
            throw new org.springframework.security.access.AccessDeniedException("Community context required");
        }
        return resolved;
    }
}
