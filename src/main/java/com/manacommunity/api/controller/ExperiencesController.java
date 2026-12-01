package com.manacommunity.api.controller;

import com.manacommunity.api.experiences.service.ExperiencesService;
import com.manacommunity.api.experiences.service.ExperiencesService.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController
@RequestMapping("/api/v1/experiences")
@RequiredArgsConstructor
public class ExperiencesController {

    private final ExperiencesService experiencesService;
    private final LoggedInUserService loggedInUserService;

    record Partner(
        String id, String name, String category, String emoji, String backdropColor,
        String tagline, String description, String address, String area,
        double rating, int reviewCount, boolean isVerified, boolean isFeatured,
        String discountForMembers, String contactPhone, String bookingUrl,
        List<String> amenities, String openHours, String priceRange,
        List<String> experienceIds
    ) {}

    record CoachingSession(
        String sessionId, String partnerId, String partnerName, String sport, String emoji,
        String coachName, String coachBio, String level,
        int durationMins, int pricePerSession, int groupSizeMax,
        List<Map<String, Object>> availableSlots, String venue, String area
    ) {}

    record InterestMatch(
        String residentName, String residentInitials, String flat,
        List<String> sharedInterests, int matchScore, boolean openToGroup
    ) {}

    record BuddyMessage(
        String id, String role, String text, String createdAt
    ) {}

    // ── Experiences ────────────────────────────────────────────────────────────

    @GetMapping
    public List<ExperienceDto> getExperiences(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Boolean featured,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String q) {
        Long communityId = resolveCommunityId(principal);
        String search = query != null ? query : q;
        return experiencesService.getExperiences(communityId, featured, category, search);
    }

    @PostMapping
    public ResponseEntity<ExperienceDto> createExperience(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody CreateExperienceRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(experiencesService.createExperience(user, req));
    }

    @GetMapping("/{id}")
    public Map<String, Object> getExperience(@PathVariable String id) {
        return Map.of("experience", experiencesService.getExperience(id));
    }

    // ── Booking ────────────────────────────────────────────────────────────────

    @PostMapping("/book")
    public BookResult book(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody BookRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        return experiencesService.bookExperience(user, req);
    }

    @GetMapping("/my-bookings")
    public List<BookingDto> getMyBookings(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return experiencesService.getMyBookings(user);
    }

    @PostMapping({"/bookings/{bookingId}/cancel", "/{bookingId}/cancel"})
    public Map<String, Object> cancelBooking(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String bookingId) {
        AppUser user = loggedInUserService.resolve(principal);
        return experiencesService.cancelBooking(user, bookingId);
    }

    // ── Commerce & Organizer Analytics ─────────────────────────────────────────

    @PostMapping("/coupons/validate")
    public CouponResult validateCoupon(@RequestBody Map<String, Object> body) {
        String code = (String) body.getOrDefault("code", "");
        double original = ((Number) body.getOrDefault("originalAmount", body.getOrDefault("amount", 500))).doubleValue();
        return experiencesService.validateCoupon(code, original);
    }

    @PostMapping({"/waitlist", "/{id}/waitlist"})
    public WaitlistEntryDto joinWaitlist(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable(required = false) String id,
            @RequestBody Map<String, Object> body) {
        AppUser user = principal != null ? loggedInUserService.resolve(principal) : null;
        String expId = id != null ? id : (String) body.getOrDefault("experienceId", "exp-001");
        String name = (String) body.getOrDefault("name", "");
        String phone = (String) body.getOrDefault("phone", "");
        return experiencesService.joinWaitlist(user, expId, name, phone);
    }

    @PostMapping({"/refund", "/bookings/{bookingId}/refund"})
    public RefundRequestDto requestRefund(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable(required = false) String bookingId,
            @RequestBody Map<String, Object> body) {
        AppUser user = loggedInUserService.resolve(principal);
        String bId = bookingId != null ? bookingId : (String) body.getOrDefault("bookingId", "");
        String reason = (String) body.getOrDefault("reason", "");
        double amount = ((Number) body.getOrDefault("amount", 0)).doubleValue();
        return experiencesService.requestRefund(user, bId, reason, amount);
    }

    @GetMapping({"/organizer", "/my-organized"})
    public List<ExperienceDto> getOrganizerExperiences(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return experiencesService.getOrganizerExperiences(user);
    }

    @GetMapping({"/organizer/{id}/report", "/{id}/organizer-report"})
    public OrganizerReportDto getOrganizerReport(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String id) {
        AppUser user = loggedInUserService.resolve(principal);
        return experiencesService.getOrganizerReport(user, id);
    }

    // ── Partners, Coaching & Reviews ───────────────────────────────────────────

    @GetMapping("/partners")
    public List<Partner> getPartners(@RequestParam(required = false) String category) {
        return Collections.emptyList();
    }

    @GetMapping("/coaching")
    public List<CoachingSession> getCoachingSessions(@RequestParam(required = false) String sport) {
        return Collections.emptyList();
    }

    @GetMapping("/{id}/reviews")
    public List<ReviewDto> getReviews(@PathVariable String id) {
        return experiencesService.getReviews(id);
    }

    @PostMapping("/reviews")
    public ReviewDto submitReview(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody ReviewRequest req) {
        AppUser user = principal != null ? loggedInUserService.resolve(principal) : null;
        return experiencesService.submitReview(user, req);
    }

    // ── Mana Buddy AI ──────────────────────────────────────────────────────────

    @GetMapping("/buddy/interests")
    public List<String> getUserInterests(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return experiencesService.getUserInterests(user);
    }

    @PutMapping("/buddy/interests")
    public Map<String, Object> saveUserInterests(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        AppUser user = loggedInUserService.resolve(principal);
        @SuppressWarnings("unchecked")
        List<String> interests = (List<String>) body.getOrDefault("interests", List.of());
        return experiencesService.saveUserInterests(user, interests);
    }

    @PostMapping("/buddy/recommendations")
    public List<Map<String, Object>> getBuddyRecommendations(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Long communityId = resolveCommunityId(principal);
        @SuppressWarnings("unchecked")
        List<String> interests = (List<String>) body.getOrDefault("interests", List.of());
        return experiencesService.getBuddyRecommendations(communityId, interests);
    }

    @PostMapping("/buddy/itinerary")
    public List<ItineraryItemDto> buildItinerary(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) Map<String, Object> body) {
        return experiencesService.buildItinerary(resolveCommunityId(principal));
    }

    @GetMapping("/buddy/matches")
    public List<InterestMatch> getInterestMatches() {
        return Collections.emptyList();
    }

    @PostMapping("/buddy/chat")
    public BuddyMessage buddyChat(@RequestBody Map<String, Object> body) {
        String text = ((String) body.getOrDefault("message", "")).toLowerCase();
        String response;
        if (text.contains("weekend") || text.contains("plan")) {
            response = "I can plan a weekend schedule using live community experiences listed in your society.";
        } else if (text.contains("free") || text.contains("budget")) {
            response = "Check the Experiences feed with the Free filter to see upcoming free workshops and meetups.";
        } else if (text.contains("sport") || text.contains("cricket") || text.contains("fitness")) {
            response = "Browse Sports & Fitness experiences to view live slot availability in your community.";
        } else {
            response = "I can help suggest upcoming community experiences and build your weekend itinerary.";
        }
        return new BuddyMessage("msg-" + System.currentTimeMillis(), "buddy", response,
            LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE));
    }

    private Long resolveCommunityId(UserPrincipal principal) {
        if (principal == null) return null;
        AppUser user = loggedInUserService.resolve(principal);
        return user.getCommunity() != null ? user.getCommunity().getId() : null;
    }
}
