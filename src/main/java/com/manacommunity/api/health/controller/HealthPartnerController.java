package com.manacommunity.api.health.controller;

import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.health.dto.HealthPartnerDtos.*;
import com.manacommunity.api.health.service.HealthPartnerService;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Local diagnostic labs and home-care partners: society admin setup, resident booking, Partner fulfilment. */
@RestController
@RequestMapping("/api/health")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class HealthPartnerController {

    private static final String SOCIETY_ADMIN = "hasAnyRole('SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN')";

    private final HealthPartnerService partnerService;

    // ── Resident endpoints ────────────────────────────────────────────────────

    @GetMapping("/labs/packages")
    public List<LabPackageView> getLabPackages() {
        return partnerService.getVerifiedLabPackages(TenantContext.requireCommunityId());
    }

    @GetMapping("/homecare/providers")
    public List<HomecareProviderView> getHomecareProviders() {
        return partnerService.getVerifiedHomecareProviders(TenantContext.requireCommunityId());
    }

    @PostMapping("/homecare/bookings")
    public HomecareBookingView bookHomecare(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody BookHomecareRequest request) {
        return partnerService.bookHomecare(TenantContext.requireCommunityId(), principal.getId(), request);
    }

    @GetMapping("/homecare/bookings/my")
    public List<HomecareBookingView> getMyHomecareBookings(@AuthenticationPrincipal UserPrincipal principal) {
        return partnerService.getMyHomecareBookings(TenantContext.requireCommunityId(), principal.getId());
    }

    // ── Society Admin endpoints ───────────────────────────────────────────────

    @GetMapping("/admin/partners")
    @PreAuthorize(SOCIETY_ADMIN)
    public List<HealthPartnerAdminView> getPartnersForAdmin() {
        return partnerService.getPartnersForAdmin(TenantContext.requireCommunityId());
    }

    @PostMapping("/admin/partners")
    @PreAuthorize(SOCIETY_ADMIN)
    public HealthPartnerAdminView addPartner(@Valid @RequestBody AddPartnerRequest request) {
        return partnerService.addPartner(TenantContext.requireCommunityId(), request);
    }

    @PutMapping("/admin/partners/{partnerId}/verified")
    @PreAuthorize(SOCIETY_ADMIN)
    public HealthPartnerAdminView setVerified(@PathVariable Long partnerId, @RequestParam boolean verified) {
        return partnerService.setVerified(TenantContext.requireCommunityId(), partnerId, verified);
    }

    @PutMapping("/admin/partners/{partnerId}/account")
    @PreAuthorize(SOCIETY_ADMIN)
    public HealthPartnerAdminView linkAccount(@PathVariable Long partnerId, @RequestBody Map<String, String> body) {
        return partnerService.linkAccount(TenantContext.requireCommunityId(), partnerId, body.get("phone"));
    }

    // ── Partner App endpoints ─────────────────────────────────────────────────

    @GetMapping("/partner/profile")
    public List<HealthPartnerAdminView> getPartnerProfiles(@AuthenticationPrincipal UserPrincipal principal) {
        return partnerService.getMyPartnerProfiles(TenantContext.requireCommunityId(), principal.getId());
    }

    @GetMapping("/partner/lab-bookings")
    public List<PartnerLabBookingView> getPartnerLabBookings(@AuthenticationPrincipal UserPrincipal principal) {
        return partnerService.getPartnerLabBookings(TenantContext.requireCommunityId(), principal.getId());
    }

    @PutMapping("/partner/lab-bookings/{bookingUuid}/assign")
    public PartnerLabBookingView assignLabCollector(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID bookingUuid,
            @Valid @RequestBody AssignCollectorRequest request) {
        return partnerService.assignLabCollector(TenantContext.requireCommunityId(), principal.getId(), bookingUuid, request);
    }

    @PutMapping("/partner/lab-bookings/{bookingUuid}/status")
    public PartnerLabBookingView updateLabStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID bookingUuid,
            @Valid @RequestBody UpdateLabStatusRequest request) {
        return partnerService.updateLabStatus(TenantContext.requireCommunityId(), principal.getId(), bookingUuid, request);
    }

    @GetMapping("/partner/homecare-bookings")
    public List<HomecareBookingView> getPartnerHomecareBookings(@AuthenticationPrincipal UserPrincipal principal) {
        return partnerService.getPartnerHomecareBookings(TenantContext.requireCommunityId(), principal.getId());
    }

    @PutMapping("/partner/homecare-bookings/{bookingUuid}/assign")
    public HomecareBookingView assignHomecareCaregiver(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID bookingUuid,
            @Valid @RequestBody AssignCaregiverRequest request) {
        return partnerService.assignHomecareCaregiver(TenantContext.requireCommunityId(), principal.getId(), bookingUuid, request);
    }

    @PutMapping("/partner/homecare-bookings/{bookingUuid}/status")
    public HomecareBookingView updateHomecareStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID bookingUuid,
            @Valid @RequestBody UpdateHomecareStatusRequest request) {
        return partnerService.updateHomecareStatus(TenantContext.requireCommunityId(), principal.getId(), bookingUuid, request);
    }

    @GetMapping("/partner/packages")
    public List<LabPackageView> getPartnerPackages(@AuthenticationPrincipal UserPrincipal principal) {
        return partnerService.getPartnerPackages(TenantContext.requireCommunityId(), principal.getId());
    }

    @PostMapping("/partner/packages")
    public LabPackageView createPartnerPackage(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateLabPackageRequest request) {
        return partnerService.createPartnerPackage(TenantContext.requireCommunityId(), principal.getId(), request);
    }

    @PutMapping("/partner/packages/{packageId}/active")
    public LabPackageView setPackageActive(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long packageId,
            @RequestParam boolean active) {
        return partnerService.setPackageActive(TenantContext.requireCommunityId(), principal.getId(), packageId, active);
    }
}
