package com.manacommunity.api.homeservice.controller;

import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.homeservice.dto.HomeServiceTechnicianRequest;
import com.manacommunity.api.homeservice.dto.HomeServiceTechnicianView;
import com.manacommunity.api.homeservice.model.entity.HomeServiceWorkerEntity;
import com.manacommunity.api.homeservice.model.entity.WorkerAvailabilitySlotEntity;
import com.manacommunity.api.homeservice.model.entity.WorkerFlatAssignmentEntity;
import com.manacommunity.api.homeservice.model.entity.WorkerServiceSkillEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceVerificationStatus;
import com.manacommunity.api.homeservice.service.HomeServiceWorkerService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController("homeServiceWorkerController")
@RequestMapping("/api/v1/home-services/workers")
@RequiredArgsConstructor
public class HomeServiceWorkerController {
    private final HomeServiceWorkerService workerService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ResponseEntity<List<HomeServiceWorkerEntity>> getWorkers(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) BigDecimal minRating,
            @RequestParam(required = false) HomeServiceVerificationStatus status) {
        AppUser actor = requireUser(principal);
        HomeServiceVerificationStatus visibleStatus = isAdministrator(actor) ? status : HomeServiceVerificationStatus.VERIFIED;
        return ResponseEntity.ok(workerService.getWorkers(activeCommunityId(), category, minRating, visibleStatus));
    }

    @GetMapping("/{id}")
    public ResponseEntity<HomeServiceWorkerEntity> getWorkerById(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        HomeServiceWorkerEntity worker = workerService.getWorkerById(id, activeCommunityId());
        if (!isAdministrator(actor)
                && !String.valueOf(actor.getId()).equals(worker.getUserId())
                && (Boolean.FALSE.equals(worker.getActive()) || worker.getVerificationStatus() != HomeServiceVerificationStatus.VERIFIED)) {
            throw new org.springframework.security.access.AccessDeniedException("Worker profile is not available.");
        }
        return ResponseEntity.ok(worker);
    }

    @GetMapping("/{id}/skills")
    public ResponseEntity<List<WorkerServiceSkillEntity>> getSkills(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireUser(principal);
        return ResponseEntity.ok(workerService.getWorkerSkills(id, activeCommunityId()));
    }

    @GetMapping("/{id}/slots")
    public ResponseEntity<List<WorkerAvailabilitySlotEntity>> getSlots(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireUser(principal);
        return ResponseEntity.ok(workerService.getWorkerSlots(id, activeCommunityId()));
    }

    @GetMapping("/{id}/flats")
    public ResponseEntity<List<WorkerFlatAssignmentEntity>> getFlats(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        return ResponseEntity.ok(workerService.getWorkerFlats(
                id, activeCommunityId(), actor.getId(), isAdministrator(actor)));
    }

    @PostMapping
    public ResponseEntity<HomeServiceTechnicianView> registerWorker(
            @jakarta.validation.Valid @RequestBody HomeServiceTechnicianRequest worker,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        requireAdministrator(actor);
        return ResponseEntity.ok(workerService.registerWorker(worker, activeCommunityId()));
    }

    private AppUser requireUser(UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        return loggedInUserService.resolve(principal);
    }

    private String activeCommunityId() {
        return String.valueOf(TenantContext.requireCommunityId());
    }

    private boolean isAdministrator(AppUser user) {
        String role = user.getRole() == null ? "" : user.getRole().replace("ROLE_", "").toUpperCase();
        return role.equals("ADMIN") || role.equals("COMMUNITY_ADMIN") || role.equals("SUPER_ADMIN");
    }

    private void requireAdministrator(AppUser user) {
        if (!isAdministrator(user)) throw new AccessDeniedException("Administrator access is required.");
    }
}
