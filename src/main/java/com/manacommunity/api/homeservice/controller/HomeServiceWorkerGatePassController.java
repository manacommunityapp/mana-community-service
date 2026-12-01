package com.manacommunity.api.homeservice.controller;

import com.manacommunity.api.homeservice.dto.HomeServiceGatePassScanRequest;
import com.manacommunity.api.homeservice.model.entity.GatePassScanLogEntity;
import com.manacommunity.api.homeservice.model.entity.WorkerGatePassRecordEntity;
import com.manacommunity.api.homeservice.service.HomeServiceWorkerGatePassService;
import com.manacommunity.api.homeservice.service.HomeServiceWorkerService;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController("homeServiceWorkerGatePassController")
@RequestMapping("/api/v1/home-services/gate-passes")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class HomeServiceWorkerGatePassController {
    private final HomeServiceWorkerGatePassService gatePassService;
    private final HomeServiceWorkerService workerService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/worker/{workerId}")
    public ResponseEntity<WorkerGatePassRecordEntity> getGatePass(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String workerId
) {
        AppUser actor = requireUser(principal);
        String communityId = activeCommunityId();
        var worker = workerService.getWorkerById(workerId, communityId);
        if (!isAdministrator(actor) && !String.valueOf(actor.getId()).equals(worker.getUserId())) {
            throw new AccessDeniedException("Only the assigned worker or a community administrator can view this gate pass.");
        }
        return ResponseEntity.ok(gatePassService.getGatePass(workerId, communityId));
    }

    @PostMapping("/scan")
    public ResponseEntity<GatePassScanLogEntity> scanGatePass(@RequestBody HomeServiceGatePassScanRequest req,
                                                               @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        if (!isAdministrator(actor) && !hasRole(actor, "GUARD", "SECURITY", "SECURITY_GUARD", "SECURITY_STAFF")) {
            throw new AccessDeniedException("Security staff access is required to scan gate passes.");
        }
        req.setGuardUserId(String.valueOf(actor.getId()));
        req.setGuardName(actor.getName());
        return ResponseEntity.ok(gatePassService.recordScan(req, activeCommunityId()));
    }

    @GetMapping("/worker/{workerId}/history")
    public ResponseEntity<List<GatePassScanLogEntity>> getHistory(@PathVariable String workerId,
                                                                  @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        String communityId = activeCommunityId();
        var worker = workerService.getWorkerById(workerId, communityId);
        if (!isAdministrator(actor) && !hasRole(actor, "GUARD", "SECURITY", "SECURITY_GUARD", "SECURITY_STAFF")
                && !String.valueOf(actor.getId()).equals(worker.getUserId())) {
            throw new AccessDeniedException("You cannot view this gate-pass history.");
        }
        return ResponseEntity.ok(gatePassService.getScanHistory(workerId, communityId));
    }

    private AppUser requireUser(UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        return loggedInUserService.resolve(principal);
    }

    private String activeCommunityId() {
        return String.valueOf(TenantContext.requireCommunityId());
    }

    private boolean isAdministrator(AppUser user) {
        return hasRole(user, "ADMIN", "COMMUNITY_ADMIN", "SUPER_ADMIN");
    }

    private boolean hasRole(AppUser user, String... roles) {
        String role = user.getRole() == null ? "" : user.getRole().replace("ROLE_", "").toUpperCase();
        return java.util.Arrays.asList(roles).contains(role);
    }
}
