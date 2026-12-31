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
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<ParcelView> receiveParcel(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody ReceiveParcelRequest request) {
        ParcelRecord parcel = parcelService.receiveParcel(
                ErpTenantGuard.requireCommunityId(principal),
                request.getFlatNo(),
                request.getCourierName(),
                request.getTrackingNumber(),
                ErpTenantGuard.requireUserId(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(ParcelView.forStaff(parcel));
    }

    /** Waiting, collected today and received this month: the society's for staff, your own for residents. */
    public record ParcelStats(long pendingCount, long collectedTodayCount, long totalThisMonth) {}

    @GetMapping("/stats")
    public ResponseEntity<ParcelStats> stats(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        java.util.List<ParcelRecord> parcels;
        if (ErpTenantGuard.isCommunityStaff(principal)) {
            parcels = parcelService.getAllParcels(communityId);
        } else {
            AppUser me = loggedInUserService.resolve(principal);
            parcels = parcelService.getResidentParcels(communityId, me.getId(), me.getFlatNo());
        }
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        java.time.LocalDateTime monthStart = today.withDayOfMonth(1).atStartOfDay();
        long pending = parcels.stream().filter(p -> !"COLLECTED".equals(p.getStatus())).count();
        long collectedToday = parcels.stream().filter(p -> p.getCollectedAt() != null && p.getCollectedAt().toLocalDate().equals(today)).count();
        long month = parcels.stream().filter(p -> p.getCreatedAt() != null && !p.getCreatedAt().isBefore(monthStart)).count();
        return ResponseEntity.ok(new ParcelStats(pending, collectedToday, month));
    }

    @GetMapping
    public ResponseEntity<List<ParcelView>> getParcels(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String flatNo) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        if (!ErpTenantGuard.isCommunityStaff(principal)) {
            // Residents see only their own parcels, never the whole society's deliveries.
            AppUser me = loggedInUserService.resolve(principal);
            return ResponseEntity.ok(parcelService.getResidentParcels(communityId, me.getId(), me.getFlatNo())
                    .stream().map(ParcelView::forResident).toList());
        }
        return ResponseEntity.ok(parcelService.getPendingParcels(communityId, flatNo)
                .stream().map(ParcelView::forStaff).toList());
    }

    @PostMapping("/{id}/generate-otp")
    public ResponseEntity<ParcelView> generateOtp(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        Long expectedCid = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        if (ErpTenantGuard.isCommunityStaff(principal)) {
            // Staff can issue a new code, but only the resident sees it (in their Package Room).
            return ResponseEntity.ok(ParcelView.forStaff(parcelService.generateCollectionOtp(id, expectedCid)));
        }
        AppUser me = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ParcelView.forResident(
                parcelService.generateCollectionOtp(id, expectedCid, me.getId(), me.getFlatNo())));
    }

    @PostMapping("/{id}/collect")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<ParcelView> collectParcel(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        String otp = body.get("otp");
        Long expectedCid = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        ParcelRecord collected = parcelService.collectParcel(id, otp, expectedCid);
        collected.setCollectedByUserId(ErpTenantGuard.requireUserId(principal));
        return ResponseEntity.ok(ParcelView.forStaff(parcelService.save(collected)));
    }

    /**
     * A parcel as the caller may see it. The pickup code is the resident's proof of collection,
     * so it goes only to the resident; staff see just whether a code has been issued and type in
     * the code the resident shows them.
     */
    public record ParcelView(Long id, Long communityId, String flatNo, Long residentUserId, String courierName,
                             String trackingNumber, String photoUrl, String status, String collectionOtp,
                             boolean otpIssued, java.time.LocalDateTime otpExpiresAt,
                             java.time.LocalDateTime collectedAt, java.time.LocalDateTime createdAt) {
        public static ParcelView forResident(ParcelRecord p) {
            return of(p, p.getCollectionOtp());
        }

        public static ParcelView forStaff(ParcelRecord p) {
            return of(p, null);
        }

        private static ParcelView of(ParcelRecord p, String otp) {
            boolean issued = p.getCollectionOtp() != null && !"COLLECTED".equals(p.getStatus());
            return new ParcelView(p.getId(), p.getCommunityId(), p.getFlatNo(), p.getResidentUserId(),
                    p.getCourierName(), p.getTrackingNumber(), p.getPhotoUrl(), p.getStatus(),
                    "COLLECTED".equals(p.getStatus()) ? null : otp, issued, p.getOtpExpiresAt(),
                    p.getCollectedAt(), p.getCreatedAt());
        }
    }

    @Data
    public static class ReceiveParcelRequest {
        private String flatNo;
        private String courierName;
        private String trackingNumber;
    }
}
