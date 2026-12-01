package com.manacommunity.api.amenity.controller;

import com.manacommunity.api.amenity.entity.*;
import com.manacommunity.api.amenity.repository.FacilityRepository;
import com.manacommunity.api.amenity.repository.FacilitySlotRepository;
import com.manacommunity.api.amenity.service.SlotBookingService;
import com.manacommunity.api.amenity.service.WaitlistPromotionService;
import com.manacommunity.api.rbac.service.CrossSocietyTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/amenity-booking")
@RequiredArgsConstructor
public class AmenityBookingController {

    private final FacilityRepository facilityRepository;
    private final SlotBookingService bookingService;
    private final WaitlistPromotionService waitlistService;
    private final CrossSocietyTenantGuard tenantGuard;

    @Autowired(required = false)
    private LoggedInUserService loggedInUserService;

    private final FacilitySlotRepository slotRepository;

    // ── Facilities ──

    @GetMapping("/facilities/{communityId}")
    public ResponseEntity<List<Facility>> getFacilities(@PathVariable Long communityId) {
        tenantGuard.assertMatchesActiveTenant(communityId);
        return ResponseEntity.ok(facilityRepository.findByCommunityIdAndActiveTrue(communityId));
    }

    @PostMapping("/facilities")
    @PreAuthorize("hasAuthority('View Admin')")
    public ResponseEntity<Facility> createFacility(@RequestBody Facility facility) {
        tenantGuard.assertMatchesActiveTenant(facility.getCommunityId());
        return ResponseEntity.ok(facilityRepository.save(facility));
    }

    // ── Slot Management ──

    @GetMapping("/slots/{facilityId}")
    public ResponseEntity<List<FacilitySlot>> getSlots(
            @PathVariable Long facilityId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        assertFacilityBelongsToTenant(facilityId);
        return ResponseEntity.ok(bookingService.getSlotsForDate(facilityId, date));
    }

    @GetMapping("/slots/{facilityId}/available")
    public ResponseEntity<List<FacilitySlot>> getAvailableSlots(
            @PathVariable Long facilityId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        assertFacilityBelongsToTenant(facilityId);
        return ResponseEntity.ok(bookingService.getAvailableSlots(facilityId, date));
    }

    @PostMapping("/slots/{facilityId}/generate")
    @PreAuthorize("hasAuthority('View Admin')")
    public ResponseEntity<List<FacilitySlot>> generateSlots(
            @PathVariable Long facilityId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        assertFacilityBelongsToTenant(facilityId);
        return ResponseEntity.ok(bookingService.generateSlotsForDate(facilityId, date));
    }

    // ── Booking (Identity derived strictly from authenticated principal & tenant context) ──

    @PostMapping("/book/{slotId}")
    public ResponseEntity<SlotBookingService.BookingResult> bookSlot(
            @PathVariable Long slotId,
            @Valid @RequestBody(required = false) BookRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSlotBelongsToTenant(slotId);
        ResolvedActor actor = resolveActor(principal,
                request != null ? request.residentId() : null,
                request != null ? request.flatNo() : null);
        return ResponseEntity.ok(bookingService.bookSlot(slotId, actor.residentId(), actor.flatNo()));
    }

    @PostMapping("/cancel/{slotId}")
    public ResponseEntity<SlotBookingService.CancelResult> cancelBooking(
            @PathVariable Long slotId,
            @Valid @RequestBody(required = false) ResidentActionRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSlotBelongsToTenant(slotId);
        Long requestedResidentId = body != null ? body.residentId() : null;
        ResolvedActor actor = resolveActor(principal, requestedResidentId, null);
        return ResponseEntity.ok(bookingService.cancelBooking(slotId, actor.residentId()));
    }

    // ── Waitlist ──

    @PostMapping("/waitlist/{slotId}/join")
    public ResponseEntity<WaitlistPromotionService.WaitlistResult> joinWaitlist(
            @PathVariable Long slotId,
            @Valid @RequestBody(required = false) BookRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSlotBelongsToTenant(slotId);
        ResolvedActor actor = resolveActor(principal,
                request != null ? request.residentId() : null,
                request != null ? request.flatNo() : null);
        return ResponseEntity.ok(waitlistService.joinWaitlist(slotId, actor.residentId(), actor.flatNo()));
    }

    @PostMapping("/waitlist/{slotId}/accept")
    public ResponseEntity<SlotBookingService.BookingResult> acceptOffer(
            @PathVariable Long slotId,
            @Valid @RequestBody(required = false) ResidentActionRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSlotBelongsToTenant(slotId);
        Long requestedResidentId = body != null ? body.residentId() : null;
        ResolvedActor actor = resolveActor(principal, requestedResidentId, null);
        return ResponseEntity.ok(waitlistService.acceptOffer(slotId, actor.residentId()));
    }

    @PostMapping("/waitlist/{slotId}/cancel")
    public ResponseEntity<Map<String, String>> cancelWaitlist(
            @PathVariable Long slotId,
            @Valid @RequestBody(required = false) ResidentActionRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSlotBelongsToTenant(slotId);
        Long requestedResidentId = body != null ? body.residentId() : null;
        ResolvedActor actor = resolveActor(principal, requestedResidentId, null);
        waitlistService.cancelFromWaitlist(slotId, actor.residentId());
        return ResponseEntity.ok(Map.of("status", "removed"));
    }

    @GetMapping("/waitlist/{slotId}/size")
    public ResponseEntity<Map<String, Long>> waitlistSize(@PathVariable Long slotId) {
        assertSlotBelongsToTenant(slotId);
        return ResponseEntity.ok(Map.of("size", waitlistService.getWaitlistSize(slotId)));
    }

    @PostMapping("/waitlist/process-expired")
    @PreAuthorize("hasAuthority('View Admin')")
    public ResponseEntity<Map<String, Integer>> processExpired() {
        int promoted = waitlistService.processExpiredOffers();
        return ResponseEntity.ok(Map.of("promotedCount", promoted));
    }

    @GetMapping("/waitlist/my-entries")
    public ResponseEntity<Page<BookingWaitlist>> myWaitlist(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        ResolvedActor actor = resolveActor(principal, null, null);
        return ResponseEntity.ok(waitlistService.getMyWaitlistEntries(actor.residentId(), boundedPage(page, size)));
    }

    @GetMapping("/waitlist/my-entries/{residentId}")
    public ResponseEntity<Page<BookingWaitlist>> myWaitlistByResident(
            @PathVariable Long residentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        ResolvedActor actor = resolveActor(principal, residentId, null);
        return ResponseEntity.ok(waitlistService.getMyWaitlistEntries(actor.residentId(), boundedPage(page, size)));
    }

    private ResolvedActor resolveActor(UserPrincipal principal, Long requestedResidentId, String requestedFlatNo) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required for amenity booking operations");
        }
        AppUser user = loggedInUserService != null ? loggedInUserService.resolve(principal) : principal.getUser();
        Long authUserId = user != null ? user.getId() : principal.getId();
        boolean isAdmin = principal.getAuthorities().stream()
                .anyMatch(authority -> "View Admin".equals(authority.getAuthority()));
        if (requestedResidentId != null && !requestedResidentId.equals(authUserId)) {
            throw new AccessDeniedException("Cannot act on behalf of another resident");
        }
        Long effectiveResidentId = authUserId;

        String verifiedFlatNo = user != null ? user.getFlatNo() : null;
        if (!isAdmin && verifiedFlatNo != null && !verifiedFlatNo.isBlank()) {
            if (requestedFlatNo != null && !requestedFlatNo.isBlank()
                    && !verifiedFlatNo.equalsIgnoreCase(requestedFlatNo.trim())) {
                throw new AccessDeniedException("Requested flat does not match authenticated resident flat");
            }
            return new ResolvedActor(effectiveResidentId, verifiedFlatNo);
        }

        String effectiveFlatNo = (requestedFlatNo != null && !requestedFlatNo.isBlank())
                ? requestedFlatNo.trim()
                : (verifiedFlatNo != null ? verifiedFlatNo
                        : (principal.getFlatId() != null ? String.valueOf(principal.getFlatId()) : null));
        return new ResolvedActor(effectiveResidentId, effectiveFlatNo);
    }

    private void assertFacilityBelongsToTenant(Long facilityId) {
        Facility f = facilityRepository.findById(facilityId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Facility not found"));
        tenantGuard.assertMatchesActiveTenant(f.getCommunityId());
    }

    private void assertSlotBelongsToTenant(Long slotId) {
        FacilitySlot slot = slotRepository.findById(slotId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Facility slot not found"));
        tenantGuard.assertMatchesActiveTenant(slot.getCommunityId());
    }

    private record ResolvedActor(Long residentId, String flatNo) {}

    private static PageRequest boundedPage(int page, int size) {
        if (page < 0 || size < 1) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be non-negative and size must be positive");
        return PageRequest.of(page, Math.min(size, 100));
    }

    public record BookRequest(@Positive Long residentId, @Size(max = 50) String flatNo) {}
    public record ResidentActionRequest(@Positive Long residentId) {}
}
