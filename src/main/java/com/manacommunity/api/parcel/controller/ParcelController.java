package com.manacommunity.api.parcel.controller;

import com.manacommunity.api.parcel.entity.ParcelRecord;
import com.manacommunity.api.parcel.service.ParcelService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/parcels")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ParcelController {

    private final ParcelService parcelService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','STAFF')")
    public ResponseEntity<ParcelRecord> receiveParcel(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody ReceiveParcelRequest request) {
        ParcelRecord parcel = parcelService.receiveParcel(
                ErpTenantGuard.requireCommunityId(principal),
                request.getFlatNo(),
                request.getCourierName(),
                request.getTrackingNumber(),
                ErpTenantGuard.requireUserId(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(parcel);
    }

    @GetMapping
    public ResponseEntity<List<ParcelRecord>> getParcels(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String flatNo) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        if (!ErpTenantGuard.isCommunityStaff(principal)) {
            // Residents see only their own parcels, never the whole society's deliveries.
            AppUser me = loggedInUserService.resolve(principal);
            return ResponseEntity.ok(parcelService.getResidentParcels(communityId, me.getId(), me.getFlatNo()));
        }
        return ResponseEntity.ok(parcelService.getPendingParcels(communityId, flatNo));
    }

    @PostMapping("/{id}/generate-otp")
    public ResponseEntity<ParcelRecord> generateOtp(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        Long expectedCid = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        if (ErpTenantGuard.isCommunityStaff(principal)) {
            return ResponseEntity.ok(parcelService.generateCollectionOtp(id, expectedCid));
        }
        AppUser me = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parcelService.generateCollectionOtp(id, expectedCid, me.getId(), me.getFlatNo()));
    }

    @PostMapping("/{id}/collect")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','STAFF')")
    public ResponseEntity<ParcelRecord> collectParcel(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        String otp = body.get("otp");
        Long expectedCid = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(parcelService.collectParcel(id, otp, expectedCid));
    }

    @Data
    public static class ReceiveParcelRequest {
        private String flatNo;
        private String courierName;
        private String trackingNumber;
    }
}
