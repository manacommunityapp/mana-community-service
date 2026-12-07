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

import java.util.List;

/** Attendance irregularities. Nothing is listed unless a check has really recorded it. */
@RestController
@RequestMapping("/api/v1/hr/timeguard")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','HR_ADMIN')")
public class HrTimeGuardController {

    private final HrTimeGuardAnomalyRepository anomalyRepository;
    private final HrOrganizationRepository organizations;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/{orgId}/anomalies")
    public List<HrTimeGuardAnomaly> getAnomalies(@PathVariable Long orgId,
                                                 @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnOrganisation(orgId, principal);
        return anomalyRepository.findByOrganizationIdOrderByEventTimestampDesc(orgId);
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
