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
    public ResponseEntity<ParcelLogResponse> receive(@RequestBody ParcelReceiveRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        ParcelLog parcel = service.receive(
                ErpTenantGuard.requireCommunityId(principal),
                ErpTenantGuard.requireUserId(principal),
                req);
        return ResponseEntity.status(201).body(ParcelLogResponse.from(parcel));
    }

    @GetMapping("/pending")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','STAFF')")
    public ResponseEntity<List<ParcelLogResponse>> pending(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getPendingForCommunity(ErpTenantGuard.requireCommunityId(principal))
                .stream().map(ParcelLogResponse::from).toList());
    }

    @GetMapping("/my")
    public ResponseEntity<List<ParcelLog>> myParcels(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getMyParcels(ErpTenantGuard.requireUserId(principal)));
    }

    @PostMapping("/{id}/acknowledge")
    public ResponseEntity<ParcelLogResponse> acknowledge(@PathVariable Long id,
            @RequestBody AcknowledgeRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long expectedCid = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        ParcelLog parcel = service.acknowledge(
                id,
                ErpTenantGuard.requireUserId(principal),
                req.otp(),
                expectedCid,
                ErpTenantGuard.isCommunityStaff(principal));
        return ResponseEntity.ok(ParcelLogResponse.from(parcel));
    }

    record AcknowledgeRequest(String otp) {}
}
