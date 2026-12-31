package com.manacommunity.api.homeservices.controller;

import com.manacommunity.api.homeservices.dto.BookServiceRequest;
import com.manacommunity.api.homeservices.dto.CompleteBookingRequest;
import com.manacommunity.api.homeservices.entity.HomeServiceBooking;
import com.manacommunity.api.homeservices.entity.HomeServiceCategory;
import com.manacommunity.api.homeservices.entity.HomeServiceProvider;
import com.manacommunity.api.homeservices.service.HomeServiceMarketplaceService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.privacy.ConsentRecordRepository;
import com.manacommunity.api.config.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/home-services")
@RequiredArgsConstructor
public class HomeServiceMarketplaceController {

    private final HomeServiceMarketplaceService service;
    private final LoggedInUserService loggedInUserService;
    private final ConsentRecordRepository consentRecordRepository;

    @GetMapping("/categories")
    public ResponseEntity<List<HomeServiceCategory>> getCategories() {
        return ResponseEntity.ok(service.getCategories());
    }

    @GetMapping("/providers")
    public ResponseEntity<List<HomeServiceProvider>> getProviders(
            @RequestParam Long communityId,
            @RequestParam(required = false) Long categoryId) {
        return ResponseEntity.ok(service.getProviders(communityId, categoryId));
    }

    @GetMapping("/providers/{id}")
    public ResponseEntity<HomeServiceProvider> getProvider(@PathVariable Long id) {
        return ResponseEntity.ok(service.getProviderById(id, TenantContext.requireCommunityId()));
    }

    @PostMapping("/bookings")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HomeServiceBooking> bookService(
            @RequestBody BookServiceRequest req,
            @RequestParam Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        boolean sharingGranted = consentRecordRepository
                .findFirstByUserIdAndConsentPurposeOrderByCreatedAtDesc(user.getId(), "THIRD_PARTY_SHARING")
                .map(record -> Boolean.TRUE.equals(record.getGranted()))
                .orElse(false);
        if (!sharingGranted) throw new org.springframework.security.access.AccessDeniedException("Third-party sharing consent is required before sharing a booking with a provider.");
        HomeServiceBooking booking = service.bookService(
                TenantContext.requireCommunityId(), user.getId(), req.getProviderId(),
                req.getScheduledDate(), req.getScheduledTime(), req.getDescription(), user.getFlatNo());
        return ResponseEntity.ok(booking);
    }

    @GetMapping("/bookings")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HomeServiceBooking>> getAllBookings(
            @RequestParam Long communityId,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        requireAdministrator(actor);
        return ResponseEntity.ok(service.getAllBookings(TenantContext.requireCommunityId(), status));
    }

    @GetMapping("/bookings/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HomeServiceBooking>> getMyBookings(
            @RequestParam Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getResidentBookings(TenantContext.requireCommunityId(), user.getId()));
    }

    @PutMapping("/bookings/{id}/status")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HomeServiceBooking> updateStatus(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.updateBookingStatus(id, body.get("status"), actor.getId(),
                TenantContext.requireCommunityId(), isAdministrator(actor)));
    }

    @PostMapping("/bookings/{id}/complete")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HomeServiceBooking> completeBooking(
            @PathVariable Long id,
            @RequestBody CompleteBookingRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.completeBookingWithRating(id, user.getId(), TenantContext.requireCommunityId(),
                req.getRating(), req.getReview()));
    }

    @PutMapping("/bookings/{id}/cancel")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HomeServiceBooking> cancelBooking(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.cancelBooking(id, body.get("reason"), userId(actor),
                TenantContext.requireCommunityId()));
    }

    private void requireAdministrator(AppUser user) {
        if (!isAdministrator(user)) throw new org.springframework.security.access.AccessDeniedException("Administrator access is required.");
    }

    private boolean isAdministrator(AppUser user) {
        String role = user.getRole() == null ? "" : user.getRole().replace("ROLE_", "").toUpperCase();
        if (role.equals("ADMIN") || role.equals("COMMUNITY_ADMIN") || role.equals("SUPER_ADMIN")
                || role.equals("SOCIETY_ADMIN") || role.equals("PLATFORM_ADMIN")
                || role.equals("ESTATE_MANAGER") || role.equals("FACILITY_MANAGER")) {
            return true;
        }
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .map(a -> a.getAuthority().replace("ROLE_", "").toUpperCase())
                .anyMatch(r -> r.equals("ADMIN") || r.equals("COMMUNITY_ADMIN") || r.equals("SUPER_ADMIN")
                        || r.equals("SOCIETY_ADMIN") || r.equals("PLATFORM_ADMIN")
                        || r.equals("ESTATE_MANAGER") || r.equals("FACILITY_MANAGER"));
    }

    private Long userId(AppUser user) { return user.getId(); }
}
