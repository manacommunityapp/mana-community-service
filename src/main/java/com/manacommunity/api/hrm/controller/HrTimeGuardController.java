package com.manacommunity.api.hrm.controller;

import com.manacommunity.api.hrm.entity.HrTimeGuardAnomaly;
import com.manacommunity.api.hrm.repository.HrOrganizationRepository;
import com.manacommunity.api.hrm.repository.HrTimeGuardAnomalyRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/** Attendance irregularities and real TimeGuard telemetry stats. */
@RestController
@RequestMapping("/api/v1/hr/timeguard")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','HR_ADMIN')")
public class HrTimeGuardController {

    private final HrTimeGuardAnomalyRepository anomalyRepository;
    private final HrOrganizationRepository organizations;
    private final LoggedInUserService loggedInUserService;

    public record TimeGuardStats(
            long totalAnomalies,
            long criticalOpenCount,
            long livenessFailures,
            long quotaExceededCount,
            long geoJumps,
            long buddyPunches,
            long offShiftAttempts,
            BigDecimal estimatedLossPrevented
    ) {}

    @GetMapping("/{orgId}/anomalies")
    public List<HrTimeGuardAnomaly> getAnomalies(@PathVariable Long orgId,
                                                 @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnOrganisation(orgId, principal);
        return anomalyRepository.findByOrganizationIdOrderByEventTimestampDesc(orgId);
    }

    @GetMapping("/{orgId}/stats")
    public TimeGuardStats getStats(@PathVariable Long orgId,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnOrganisation(orgId, principal);
        List<HrTimeGuardAnomaly> all = anomalyRepository.findByOrganizationIdOrderByEventTimestampDesc(orgId);
        long criticalOpen = all.stream()
                .filter(a -> "CRITICAL".equalsIgnoreCase(a.getSeverity()) && "FLAGGED".equalsIgnoreCase(a.getStatus()))
                .count();
        long liveness = all.stream().filter(a -> "FACE_LIVENESS_FAILED".equals(a.getAnomalyType())).count();
        long quota = all.stream().filter(a -> "AGENCY_QUOTA_EXCEEDED".equals(a.getAnomalyType())).count();
        long geo = all.stream().filter(a -> "GEO_JUMP".equals(a.getAnomalyType())).count();
        long buddy = all.stream().filter(a -> "BUDDY_PUNCH_SUSPECTED".equals(a.getAnomalyType())).count();
        long offShift = all.stream().filter(a -> "OFF_SHIFT_ATTEMPT".equals(a.getAnomalyType())).count();
        BigDecimal lossPrevented = all.stream()
                .filter(a -> !"APPROVED_EXCEPTION".equalsIgnoreCase(a.getStatus()))
                .map(a -> a.getEstimatedLossAmount() != null ? a.getEstimatedLossAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new TimeGuardStats(all.size(), criticalOpen, liveness, quota, geo, buddy, offShift, lossPrevented);
    }

    @Data
    public static class ResolveAnomalyRequest {
        private String status;
        private String actionTaken;
    }

    @PostMapping("/{orgId}/anomalies/{anomalyId}/resolve")
    public HrTimeGuardAnomaly resolveAnomaly(@PathVariable Long orgId, @PathVariable String anomalyId,
                                             @RequestBody ResolveAnomalyRequest req,
                                             @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnOrganisation(orgId, principal);
        HrTimeGuardAnomaly anomaly = anomalyRepository.findById(anomalyId)
                .filter(a -> orgId.equals(a.getOrganizationId()))
                .orElseThrow(() -> new IllegalArgumentException("Anomaly not found: " + anomalyId));
        if (req.getStatus() != null) anomaly.setStatus(req.getStatus());
        if (req.getActionTaken() != null) anomaly.setActionTaken(req.getActionTaken());
        return anomalyRepository.save(anomaly);
    }

    private void requireOwnOrganisation(Long orgId, UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        boolean own = organizations.findById(orgId)
                .map(o -> user.hasRole("SUPER_ADMIN")
                        || (user.getCommunity() != null && user.getCommunity().getId().equals(o.getCommunityId())))
                .orElse(false);
        if (!own) {
            throw new AccessDeniedException("This organisation is not part of your society.");
        }
    }
}
