package com.manacommunity.api.communityops.parcel;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/parcels")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ParcelController {

    private final ParcelService service;

    @PostMapping("/receive")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','STAFF')")
    public ResponseEntity<ParcelLog> receive(@RequestBody ParcelReceiveRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(201).body(service.receive(
                ErpTenantGuard.requireCommunityId(principal),
                ErpTenantGuard.requireUserId(principal),
                req));
    }

    @GetMapping("/pending")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','STAFF')")
    public ResponseEntity<List<ParcelLog>> pending(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getPendingForCommunity(ErpTenantGuard.requireCommunityId(principal)));
    }

    @GetMapping("/my")
    public ResponseEntity<List<ParcelLog>> myParcels(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getMyParcels(ErpTenantGuard.requireUserId(principal)));
    }

    @PostMapping("/{id}/acknowledge")
    public ResponseEntity<ParcelLog> acknowledge(@PathVariable Long id,
            @RequestBody AcknowledgeRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long expectedCid = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.acknowledge(
                id,
                ErpTenantGuard.requireUserId(principal),
                req.otp(),
                expectedCid,
                ErpTenantGuard.isCommunityStaff(principal)));
    }

    record AcknowledgeRequest(String otp) {}
}
