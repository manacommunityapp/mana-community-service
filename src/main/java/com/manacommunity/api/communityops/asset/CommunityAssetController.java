package com.manacommunity.api.communityops.asset;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/assets")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class CommunityAssetController {

    private final AssetMaintenanceService service;

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','MANAGER')")
    public ResponseEntity<CommunityAsset> create(@RequestBody AssetDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.status(201).body(service.createAsset(communityId, req));
    }

    @GetMapping
    public ResponseEntity<List<CommunityAsset>> list(
            @RequestParam(required = false) AssetCategory category,
            @RequestParam(required = false) AssetStatus status,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.getAssets(communityId, category, status));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','MANAGER')")
    public ResponseEntity<CommunityAsset> update(@PathVariable Long id, @RequestBody AssetDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        CommunityAsset existing = service.getAssetOrThrow(id);
        ErpTenantGuard.requireSameCommunity(principal, existing.getCommunityId());
        return ResponseEntity.ok(service.updateAsset(id, req));
    }

    @PostMapping("/{id}/maintenance")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<AssetMaintenanceLog> logMaintenance(@PathVariable Long id,
            @RequestBody MaintenanceLogDto req,
            @AuthenticationPrincipal UserPrincipal principal) {
        CommunityAsset existing = service.getAssetOrThrow(id);
        ErpTenantGuard.requireSameCommunity(principal, existing.getCommunityId());
        return ResponseEntity.status(201).body(service.logMaintenance(id, req, ErpTenantGuard.requireUserId(principal)));
    }

    @GetMapping("/{id}/maintenance")
    public ResponseEntity<List<AssetMaintenanceLog>> history(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        CommunityAsset existing = service.getAssetOrThrow(id);
        ErpTenantGuard.requireSameCommunity(principal, existing.getCommunityId());
        return ResponseEntity.ok(service.getHistory(id));
    }

    @GetMapping("/overdue")
    public ResponseEntity<List<AssetMaintenanceSchedule>> overdue(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getOverdue(ErpTenantGuard.requireCommunityId(principal)));
    }

    @GetMapping("/upcoming")
    public ResponseEntity<List<AssetMaintenanceSchedule>> upcoming(
            @RequestParam(defaultValue = "7") int days,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getUpcoming(ErpTenantGuard.requireCommunityId(principal), days));
    }
}
