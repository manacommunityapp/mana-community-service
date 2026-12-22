package com.manacommunity.api.homeservice.controller;

import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.homeservice.dto.AdminAnalyticsDto;
import com.manacommunity.api.homeservice.model.entity.HomeServiceWorkerEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceVerificationStatus;
import com.manacommunity.api.homeservice.service.HomeServiceAdminService;
import com.manacommunity.api.homeservice.service.HomeServiceWorkerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

import com.manacommunity.api.homeservice.dto.HomeServiceTechnicianView;

@RestController("homeServiceAdminController")
@RequestMapping("/api/v1/home-services/admin")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')")
public class HomeServiceAdminController {
    private final HomeServiceAdminService adminService;
    private final HomeServiceWorkerService workerService;

    @GetMapping("/analytics")
    public ResponseEntity<AdminAnalyticsDto> getAnalytics(@AuthenticationPrincipal UserPrincipal principal) {
        String communityId = String.valueOf(TenantContext.requireCommunityId());
        return ResponseEntity.ok(adminService.getAnalytics(communityId));
    }

    @GetMapping("/workers")
    public ResponseEntity<java.util.List<HomeServiceTechnicianView>> getTechnicians() {
        return ResponseEntity.ok(workerService.getTechnicians(String.valueOf(TenantContext.requireCommunityId())));
    }

    @PutMapping("/workers/{workerId}/account")
    public ResponseEntity<HomeServiceTechnicianView> linkAccount(
            @PathVariable String workerId,
            @RequestBody java.util.Map<String, String> body) {
        return ResponseEntity.ok(workerService.linkAccount(
                workerId, body.get("phone"), String.valueOf(TenantContext.requireCommunityId())));
    }

    @PatchMapping("/workers/{workerId}/verify")
    public ResponseEntity<HomeServiceWorkerEntity> verifyWorker(
            @PathVariable String workerId,
            @RequestParam HomeServiceVerificationStatus status,
            @RequestParam(defaultValue = "true") boolean policeVerified,
            @RequestParam(defaultValue = "true") boolean communityVerified) {
        String communityId = String.valueOf(TenantContext.requireCommunityId());
        return ResponseEntity.ok(workerService.updateVerification(workerId, communityId, status, policeVerified, communityVerified));
    }
}
