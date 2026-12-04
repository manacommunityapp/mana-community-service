package com.manacommunity.api.vehicle.controller;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.vehicle.entity.VehicleBlacklist;
import com.manacommunity.api.vehicle.service.VehicleBlacklistService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/vehicles/blacklist")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','VISITORS_ADMIN','GUARD','SECURITY','STAFF')")
@RequiredArgsConstructor
public class VehicleBlacklistController {

    private final VehicleBlacklistService vehicleBlacklistService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ResponseEntity<List<VehicleBlacklist>> getBlacklist(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(vehicleBlacklistService.getBlacklist(scopedCommunityId));
    }

    @PostMapping
    public ResponseEntity<VehicleBlacklist> addToBlacklist(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody AddBlacklistRequest request) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, request.getCommunityId());
        VehicleBlacklist entry = vehicleBlacklistService.addToBlacklist(
                scopedCommunityId, request.getPlateNumber(), request.getReason(), ErpTenantGuard.requireUserId(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(entry);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> removeFromBlacklist(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        Long expectedCommunityId = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        vehicleBlacklistService.removeFromBlacklist(id, expectedCommunityId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/check")
    public ResponseEntity<java.util.Map<String, Boolean>> checkBlacklist(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam String plateNumber) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        boolean blacklisted = vehicleBlacklistService.isBlacklisted(scopedCommunityId, plateNumber);
        return ResponseEntity.ok(java.util.Map.of("blacklisted", blacklisted));
    }

    @Data
    public static class AddBlacklistRequest {
        private Long communityId;
        private String plateNumber;
        private String reason;
    }
}
