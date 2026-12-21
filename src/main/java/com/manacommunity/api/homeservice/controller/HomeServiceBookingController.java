package com.manacommunity.api.homeservice.controller;

import com.manacommunity.api.homeservice.dto.HomeServiceBookingRequest;
import com.manacommunity.api.homeservice.dto.HomeServiceBookingView;
import com.manacommunity.api.homeservice.model.entity.HomeServiceBookingEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingStatus;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingType;
import com.manacommunity.api.homeservice.model.enums.HomeServicePricingModel;
import com.manacommunity.api.homeservice.service.HomeServiceBookingService;
import com.manacommunity.api.privacy.ConsentRecordRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@RestController("homeServiceBookingController")
@RequestMapping({"/api/v1/home-services/bookings", "/v1/home-services/bookings"})
@RequiredArgsConstructor
public class HomeServiceBookingController {
    private final HomeServiceBookingService bookingService;
    private final ConsentRecordRepository consentRecordRepository;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<HomeServiceBookingView> createBooking(
            @RequestBody HomeServiceBookingRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {

        if (principal == null) throw new org.springframework.security.access.AccessDeniedException("Authentication is required.");
        var resident = loggedInUserService.resolve(principal);
        String authenticatedResidentId = String.valueOf(resident.getId());
        if (req.getResidentUserId() != null && !req.getResidentUserId().isBlank()
                && !authenticatedResidentId.equals(req.getResidentUserId())) {
            throw new org.springframework.security.access.AccessDeniedException("A booking can only be created for the authenticated resident.");
        }
        Long communityId = TenantContext.requireCommunityId();
        if (req.getCommunityId() != null && !req.getCommunityId().isBlank()
                && !String.valueOf(communityId).equals(req.getCommunityId())) {
            throw new org.springframework.security.access.AccessDeniedException("Booking community does not match the active tenant.");
        }
        boolean sharingGranted = consentRecordRepository
                .findFirstByUserIdAndConsentPurposeOrderByCreatedAtDesc(resident.getId(), "THIRD_PARTY_SHARING")
                .map(record -> Boolean.TRUE.equals(record.getGranted()))
                .orElse(false);
        if (!sharingGranted) {
            throw new org.springframework.security.access.AccessDeniedException("Third-party sharing consent is required before sending a booking to a home-service provider.");
        }
        req.setResidentUserId(authenticatedResidentId);
        req.setCommunityId(String.valueOf(communityId));
        if (resident.getFlatNo() == null || resident.getFlatNo().isBlank()) throw new org.springframework.security.access.AccessDeniedException("A verified flat is required to book a home service.");
        req.setFlatNumber(resident.getFlatNo());
        if (req.getBookingType() == null) {
            req.setBookingType(HomeServiceBookingType.ONE_TIME);
        }
        if (req.getPricingModel() == null) {
            req.setPricingModel(HomeServicePricingModel.PER_VISIT);
        }
        if (req.getStartDate() == null) {
            req.setStartDate(LocalDate.now());
        }
        if (req.getStartTime() == null) {
            req.setStartTime(LocalTime.of(10, 0));
        }
        if (req.getEndTime() == null) {
            req.setEndTime(LocalTime.of(11, 0));
        }
        if (req.getPrice() == null) {
            req.setPrice(new BigDecimal("350.00"));
        }
        if (req.getCategoryId() == null || req.getCategoryId().isBlank()) {
            req.setCategoryId("PLUMBING");
        }

        return ok(bookingService.createBooking(req), resident);
    }

    @PostMapping("/{id}/complete-otp")
    public ResponseEntity<HomeServiceBookingView> completeWithOtp(
            @PathVariable String id,
            @RequestParam(required = false) String otp,
            @RequestBody(required = false) java.util.Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        String resolvedOtp = (body != null && body.get("otp") != null) ? body.get("otp") : otp;
        return ok(bookingService.completeWithOtp(
                id, resolvedOtp, String.valueOf(actor.getId()), activeCommunityId()), actor);
    }

    @PostMapping("/{id}/complete-photo")
    public ResponseEntity<HomeServiceBookingView> completeWithPhoto(
            @PathVariable String id,
            @RequestBody(required = false) java.util.Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        java.util.Map<String, String> proof = body != null ? body : java.util.Map.of();
        return ok(bookingService.completeWithPhoto(id, proof.get("otp"), proof.get("beforePhoto"), proof.get("afterPhoto"),
                String.valueOf(actor.getId()), activeCommunityId()), actor);
    }

    @PostMapping("/{id}/new-pin")
    public ResponseEntity<HomeServiceBookingView> issueNewPin(
            @PathVariable String id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        return ok(bookingService.issueNewPin(id, String.valueOf(actor.getId()), activeCommunityId()), actor);
    }

    @PostMapping("/{id}/pay")
    public ResponseEntity<HomeServiceBookingView> processPayment(
            @PathVariable String id,
            @RequestBody(required = false) java.util.Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        BigDecimal amount = null;
        String paymentMethod = null;
        if (body != null) {
            if (body.get("amount") instanceof Number n) amount = BigDecimal.valueOf(n.doubleValue());
            if (body.get("paymentMethod") instanceof String pm) paymentMethod = pm;
        }
        return ok(bookingService.processPayment(
                id, amount, paymentMethod, String.valueOf(actor.getId()), activeCommunityId()), actor);
    }

    @GetMapping({"/mine", "/my"})
    public ResponseEntity<List<HomeServiceBookingView>> getMyBookings(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        String communityId = activeCommunityId();
        return ok(bookingService.getBookingsByResident(String.valueOf(actor.getId()), communityId), actor);
    }

    /** Jobs for the signed-in technician. */
    @GetMapping("/assigned")
    public ResponseEntity<List<HomeServiceBookingView>> getAssignedJobs(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        return ok(bookingService.getAssignedJobs(String.valueOf(actor.getId()), activeCommunityId()), actor);
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<HomeServiceBookingView> updateStatus(
            @PathVariable String id,
            @RequestParam HomeServiceBookingStatus status,
            @RequestParam(required = false) String reason,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        return ok(bookingService.updateBookingStatus(
                id, status, reason, activeCommunityId(), String.valueOf(actor.getId()), isAdministrator(actor)), actor);
    }

    @GetMapping("/resident/{residentId}")
    public ResponseEntity<List<HomeServiceBookingView>> getByResident(
            @PathVariable String residentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        boolean self = String.valueOf(actor.getId()).equals(residentId);
        if (!self && !isAdministrator(actor)) {
            throw new org.springframework.security.access.AccessDeniedException("Residents can only view their own bookings.");
        }
        return ok(bookingService.getBookingsByResident(residentId, activeCommunityId()), actor);
    }

    @GetMapping("/worker/{workerId}")
    public ResponseEntity<List<HomeServiceBookingView>> getByWorker(
            @PathVariable String workerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = requireUser(principal);
        return ok(bookingService.getBookingsByWorker(
                workerId, activeCommunityId(), String.valueOf(actor.getId()), isAdministrator(actor)), actor);
    }

    private ResponseEntity<HomeServiceBookingView> ok(HomeServiceBookingEntity booking, AppUser viewer) {
        return ResponseEntity.ok(bookingService.view(booking, String.valueOf(viewer.getId())));
    }

    private ResponseEntity<List<HomeServiceBookingView>> ok(List<HomeServiceBookingEntity> bookings, AppUser viewer) {
        return ResponseEntity.ok(bookingService.views(bookings, String.valueOf(viewer.getId())));
    }

    private AppUser requireUser(UserPrincipal principal) {
        if (principal == null) throw new org.springframework.security.access.AccessDeniedException("Authentication is required.");
        return loggedInUserService.resolve(principal);
    }

    private String activeCommunityId() {
        return String.valueOf(TenantContext.requireCommunityId());
    }

    private boolean isAdministrator(AppUser user) {
        String role = user.getRole() == null ? "" : user.getRole().replace("ROLE_", "").toUpperCase();
        return role.equals("ADMIN") || role.equals("COMMUNITY_ADMIN") || role.equals("SUPER_ADMIN");
    }
}

