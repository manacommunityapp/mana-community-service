package com.manacommunity.api.booking.controller;

import com.manacommunity.api.booking.dto.*;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.booking.service.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

@RestController
@RequestMapping("/api/resource-booking")
@RequiredArgsConstructor
public class BookingController {

    public record CancellationRequest(@Size(max = 500) String reason) {}
    public record PaymentConfirmationRequest(
            @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal fee,
            @Size(max = 500) String note) {}
    public record BookingDecisionRequest(@Size(max = 1000) String comments) {}
    public record BookingRatingRequest(@NotNull @Min(1) @Max(5) Integer rating, @Size(max = 2000) String comment) {}
    public record BlackoutRequest(@NotNull @Positive Long resourceId, @NotNull LocalDate date, @NotBlank @Size(max = 500) String reason) {}

    private final ResourceCategoryService categoryService;
    private final ResourceService resourceService;
    private final ResourceBookingService bookingService;
    private final WaitlistService waitlistService;
    private final BookingRuleService ruleService;
    private final MaintenanceService maintenanceService;
    private final CouponService couponService;
    private final BookingDashboardService dashboardService;
    private final LoggedInUserService loggedInUserService;

    // ── Resource Categories ──────────────────────────────────────

    @GetMapping("/categories")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<List<ResourceCategoryResponse>> getCategories(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (communityId == null) return ResponseEntity.ok(List.of());
        return ResponseEntity.ok(categoryService.getCategories(communityId));
    }

    @GetMapping("/categories/{id}")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<ResourceCategoryResponse> getCategory(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        return ResponseEntity.ok(categoryService.getCategory(id));
    }

    @PostMapping("/categories")
    @PreAuthorize("hasAuthority('Manage Resource Categories')")
    public ResponseEntity<ResourceCategoryResponse> createCategory(
            @Valid @RequestBody ResourceCategoryRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(categoryService.createCategory(request, user.getCommunity(), user));
    }

    @PutMapping("/categories/{id}")
    @PreAuthorize("hasAuthority('Manage Resource Categories')")
    public ResponseEntity<ResourceCategoryResponse> updateCategory(
            @PathVariable Long id,
            @Valid @RequestBody ResourceCategoryRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(categoryService.updateCategory(id, request, communityId));
    }

    @DeleteMapping("/categories/{id}")
    @PreAuthorize("hasAuthority('Manage Resource Categories')")
    public ResponseEntity<Void> deleteCategory(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        categoryService.deleteCategory(id, communityId);
        return ResponseEntity.noContent().build();
    }

    // ── Resources ────────────────────────────────────────────────

    @GetMapping("/resources")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<List<ResourceResponse>> getResources(
            @RequestParam(required = false) Long categoryId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (communityId == null) return ResponseEntity.ok(List.of());
        return ResponseEntity.ok(resourceService.getResources(communityId, categoryId));
    }

    @GetMapping("/resources/{id}")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<ResourceResponse> getResource(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(resourceService.getResource(id, communityId));
    }

    @PostMapping("/resources")
    @PreAuthorize("hasAuthority('Manage Resources')")
    public ResponseEntity<ResourceResponse> createResource(
            @Valid @RequestBody ResourceRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(resourceService.createResource(request, user.getCommunity(), user));
    }

    @PutMapping("/resources/{id}")
    @PreAuthorize("hasAuthority('Manage Resources')")
    public ResponseEntity<ResourceResponse> updateResource(
            @PathVariable Long id,
            @Valid @RequestBody ResourceRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(resourceService.updateResource(id, request, communityId));
    }

    @DeleteMapping("/resources/{id}")
    @PreAuthorize("hasAuthority('Manage Resources')")
    public ResponseEntity<Void> deleteResource(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        resourceService.deleteResource(id, communityId);
        return ResponseEntity.noContent().build();
    }

    // ── Slots & Availability ─────────────────────────────────────

    @GetMapping("/resources/{resourceId}/slots")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<List<SlotResponse>> getSlots(
            @PathVariable Long resourceId,
            @RequestParam String date,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        resourceService.getResource(resourceId, communityId);
        return ResponseEntity.ok(bookingService.generateSlots(resourceId, LocalDate.parse(date)));
    }

    @GetMapping("/resources/{resourceId}/bookings")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<List<ResourceBookingResponse>> getBookingsByResource(
            @PathVariable Long resourceId,
            @RequestParam String date,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        resourceService.getResource(resourceId, communityId);
        return ResponseEntity.ok(bookingService.getBookingsByResource(resourceId, LocalDate.parse(date)));
    }

    // ── Bookings ─────────────────────────────────────────────────

    @PostMapping("/bookings")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities', 'Book Amenity')")
    public ResponseEntity<ResourceBookingResponse> createBooking(
            @Valid @RequestBody ResourceBookingRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(bookingService.createBooking(request, user, user.getCommunity()));
    }

    @PostMapping("/bookings/recurring")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities', 'Book Amenity')")
    public ResponseEntity<List<ResourceBookingResponse>> createRecurringBookings(
            @Valid @RequestBody ResourceBookingRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(bookingService.createRecurringBookings(request, user, user.getCommunity()));
    }

    @GetMapping("/bookings/mine")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<Page<ResourceBookingResponse>> getMyBookings(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        BookingStatus bookingStatus = status != null && !status.isBlank()
                ? BookingStatus.valueOf(status.toUpperCase()) : null;
        return ResponseEntity.ok(bookingService.getMyBookings(user.getId(), bookingStatus, boundedPage(page, size)));
    }

    @GetMapping("/bookings/today")
    @PreAuthorize("hasAuthority('Manage Resources')")
    public ResponseEntity<Page<ResourceBookingResponse>> getTodaysBookings(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (communityId == null) return ResponseEntity.ok(Page.empty(boundedPage(page, size)));
        return ResponseEntity.ok(bookingService.getTodaysBookings(communityId, boundedPage(page, size)));
    }

    @GetMapping("/bookings")
    @PreAuthorize("hasAuthority('Manage Resources')")
    public ResponseEntity<Page<ResourceBookingResponse>> getAllBookings(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        List<BookingStatus> statuses = null;
        if (status != null && !status.isBlank()) {
            statuses = List.of(BookingStatus.valueOf(status.toUpperCase()));
        }
        return ResponseEntity.ok(bookingService.getAllBookings(communityId, statuses, boundedPage(page, size)));
    }

    @GetMapping("/bookings/{id}")
    @PreAuthorize("hasAuthority('View Resource Booking')")
    public ResponseEntity<ResourceBookingResponse> getBooking(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(bookingService.getBooking(id, user.getId(), communityId));
    }

    @PutMapping("/bookings/{id}/cancel")
    @PreAuthorize("hasAuthority('View Resource Booking')")
    public ResponseEntity<ResourceBookingResponse> cancelBooking(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) CancellationRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String reason = body != null ? body.reason() : null;
        return ResponseEntity.ok(bookingService.cancelBooking(id, user.getId(), reason));
    }

    @PutMapping("/bookings/{id}/admin-cancel")
    @PreAuthorize("hasAnyAuthority('Manage Resource Booking', 'Manage Resources')")
    public ResponseEntity<ResourceBookingResponse> adminCancelBooking(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) CancellationRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser actor = loggedInUserService.resolve(principal);
        String reason = body != null ? body.reason() : null;
        return ResponseEntity.ok(bookingService.adminCancelBooking(id, actor, reason));
    }

    @GetMapping("/bookings/{id}/audit-history")
    @PreAuthorize("hasAnyAuthority('Manage Resource Booking', 'Manage Resources', 'View Booking Analytics')")
    public ResponseEntity<Page<com.manacommunity.api.booking.entity.BookingAuditLog>> getAuditHistory(
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(bookingService.getAuditHistory(id, communityId, boundedPage(page, size)));
    }

    @PutMapping("/bookings/{id}/approve")
    @PreAuthorize("hasAuthority('Approve Bookings')")
    public ResponseEntity<ResourceBookingResponse> approveBooking(
            @PathVariable Long id,
            @Valid @RequestBody BookingDecisionRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String comments = body.comments();
        return ResponseEntity.ok(bookingService.approveBooking(id, user, comments));
    }

    @PutMapping("/bookings/{id}/reject")
    @PreAuthorize("hasAuthority('Approve Bookings')")
    public ResponseEntity<ResourceBookingResponse> rejectBooking(
            @PathVariable Long id,
            @Valid @RequestBody BookingDecisionRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String comments = body.comments();
        return ResponseEntity.ok(bookingService.rejectBooking(id, user, comments));
    }

    /** The guard at the amenity: today's bookings. */
    @GetMapping("/bookings/gate/today")
    @PreAuthorize("hasAnyAuthority('Manage Gate', 'Manage Resources')")
    public ResponseEntity<java.util.List<com.manacommunity.api.booking.dto.GateBookingView>> gateToday(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = gateCommunity(principal);
        return ResponseEntity.ok(communityId == null ? java.util.List.of()
                : bookingService.gateToday(communityId, java.time.LocalDateTime.now()));
    }

    @GetMapping("/bookings/gate/{code}")
    @PreAuthorize("hasAnyAuthority('Manage Gate', 'Manage Resources')")
    public ResponseEntity<com.manacommunity.api.booking.dto.GateBookingView> gateLookup(
            @PathVariable String code, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(bookingService.gateLookup(code, gateCommunity(principal), java.time.LocalDateTime.now()));
    }

    @PutMapping("/bookings/gate/{code}/check-in")
    @PreAuthorize("hasAnyAuthority('Manage Gate', 'Manage Resources')")
    public ResponseEntity<com.manacommunity.api.booking.dto.GateBookingView> gateCheckIn(
            @PathVariable String code, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(bookingService.gateCheckIn(code, gateCommunity(principal), java.time.LocalDateTime.now()));
    }

    @PutMapping("/bookings/gate/{code}/check-out")
    @PreAuthorize("hasAnyAuthority('Manage Gate', 'Manage Resources')")
    public ResponseEntity<com.manacommunity.api.booking.dto.GateBookingView> gateCheckOut(
            @PathVariable String code, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(bookingService.gateCheckOut(code, gateCommunity(principal), java.time.LocalDateTime.now()));
    }

    private Long gateCommunity(UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return user.getCommunity() != null ? user.getCommunity().getId() : null;
    }

    @PutMapping("/bookings/{id}/check-in")
    @PreAuthorize("hasAuthority('Manage Resources')")
    public ResponseEntity<ResourceBookingResponse> checkIn(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(bookingService.checkIn(id, communityId));
    }

    @PutMapping("/bookings/{id}/check-out")
    @PreAuthorize("hasAuthority('Manage Resources')")
    public ResponseEntity<ResourceBookingResponse> checkOut(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(bookingService.checkOut(id, communityId));
    }

    @PutMapping("/bookings/{id}/no-show")
    @PreAuthorize("hasAuthority('Manage Resources')")
    public ResponseEntity<ResourceBookingResponse> noShowBooking(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(bookingService.noShowBooking(id, communityId));
    }

    @PutMapping("/bookings/{id}/rate")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<ResourceBookingResponse> rateBooking(
            @PathVariable Long id,
            @Valid @RequestBody BookingRatingRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(bookingService.rateBooking(id, user.getId(), body.rating(), body.comment()));
    }

    // ── Waitlist ─────────────────────────────────────────────────

    @PostMapping("/waitlist")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities', 'Book Amenity')")
    public ResponseEntity<WaitlistResponse> joinWaitlist(
            @Valid @RequestBody WaitlistRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(waitlistService.joinWaitlist(request, user, user.getCommunity()));
    }

    @GetMapping("/waitlist/mine")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<List<WaitlistResponse>> getMyWaitlist(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(waitlistService.getMyWaitlist(user.getId()));
    }

    @DeleteMapping("/waitlist/{id}")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'View Amenities')")
    public ResponseEntity<Void> cancelWaitlist(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        waitlistService.cancelWaitlist(id, user.getId());
        return ResponseEntity.noContent().build();
    }

    // ── Business Rules ───────────────────────────────────────────

    @GetMapping("/rules")
    @PreAuthorize("hasAuthority('Manage Booking Rules')")
    public ResponseEntity<List<BusinessRuleResponse>> getRules(
            @RequestParam(required = false) Long resourceId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(ruleService.getRules(communityId, resourceId));
    }

    @PostMapping("/rules")
    @PreAuthorize("hasAuthority('Manage Booking Rules')")
    public ResponseEntity<BusinessRuleResponse> createRule(
            @Valid @RequestBody BusinessRuleRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ruleService.createRule(request, user.getCommunity()));
    }

    @PutMapping("/rules/{id}")
    @PreAuthorize("hasAuthority('Manage Booking Rules')")
    public ResponseEntity<BusinessRuleResponse> updateRule(
            @PathVariable Long id,
            @Valid @RequestBody BusinessRuleRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(ruleService.updateRule(id, request, communityId));
    }

    @DeleteMapping("/rules/{id}")
    @PreAuthorize("hasAuthority('Manage Booking Rules')")
    public ResponseEntity<Void> deleteRule(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        ruleService.deleteRule(id, communityId);
        return ResponseEntity.noContent().build();
    }

    // ── Pricing Rules ────────────────────────────────────────────

    @GetMapping("/pricing")
    @PreAuthorize("hasAuthority('Manage Pricing')")
    public ResponseEntity<List<PricingRuleResponse>> getPricingRules(
            @RequestParam(required = false) Long resourceId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(ruleService.getPricingRules(communityId, resourceId));
    }

    @PostMapping("/pricing")
    @PreAuthorize("hasAuthority('Manage Pricing')")
    public ResponseEntity<PricingRuleResponse> createPricingRule(
            @Valid @RequestBody PricingRuleRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ruleService.createPricingRule(request, user.getCommunity()));
    }

    @PutMapping("/pricing/{id}")
    @PreAuthorize("hasAuthority('Manage Pricing')")
    public ResponseEntity<PricingRuleResponse> updatePricingRule(
            @PathVariable Long id,
            @Valid @RequestBody PricingRuleRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(ruleService.updatePricingRule(id, request, communityId));
    }

    @DeleteMapping("/pricing/{id}")
    @PreAuthorize("hasAuthority('Manage Pricing')")
    public ResponseEntity<Void> deletePricingRule(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        ruleService.deletePricingRule(id, communityId);
        return ResponseEntity.noContent().build();
    }

    // ── Approval Workflows ───────────────────────────────────────

    @GetMapping("/workflows")
    @PreAuthorize("hasAuthority('Manage Workflows')")
    public ResponseEntity<List<ApprovalWorkflowResponse>> getWorkflows(
            @RequestParam(required = false) Long resourceId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(ruleService.getWorkflows(communityId, resourceId));
    }

    // ── Maintenance ──────────────────────────────────────────────

    @GetMapping("/maintenance")
    @PreAuthorize("hasAuthority('Manage Maintenance')")
    public ResponseEntity<List<MaintenanceResponse>> getMaintenanceRecords(
            @RequestParam(required = false) Long resourceId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(maintenanceService.getMaintenanceRecords(communityId, resourceId));
    }

    @PostMapping("/maintenance")
    @PreAuthorize("hasAuthority('Manage Maintenance')")
    public ResponseEntity<MaintenanceResponse> createMaintenance(
            @Valid @RequestBody MaintenanceRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(maintenanceService.createMaintenance(request, user, user.getCommunity()));
    }

    @PutMapping("/maintenance/{id}")
    @PreAuthorize("hasAuthority('Manage Maintenance')")
    public ResponseEntity<MaintenanceResponse> updateMaintenance(
            @PathVariable Long id,
            @Valid @RequestBody MaintenanceRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(maintenanceService.updateMaintenance(id, request, communityId));
    }

    @DeleteMapping("/maintenance/{id}")
    @PreAuthorize("hasAuthority('Manage Maintenance')")
    public ResponseEntity<Void> deleteMaintenance(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        maintenanceService.deleteMaintenance(id, communityId);
        return ResponseEntity.noContent().build();
    }

    // ── Blackout Dates ───────────────────────────────────────────

    @GetMapping("/blackout")
    @PreAuthorize("hasAnyAuthority('View Resource Booking', 'Manage Maintenance')")
    public ResponseEntity<List<Map<String, Object>>> getBlackoutDates(
            @RequestParam(required = false) Long resourceId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        List<MaintenanceResponse> records = maintenanceService.getMaintenanceRecords(communityId, resourceId);
        List<Map<String, Object>> blackoutList = records.stream().map(m -> {
            Map<String, Object> map = new java.util.HashMap<>();
            map.put("id", m.getId());
            map.put("resourceId", m.getResourceId());
            map.put("date", m.getStartDate() != null ? m.getStartDate().substring(0, Math.min(10, m.getStartDate().length())) : "");
            map.put("reason", m.getReason() != null ? m.getReason() : "");
            map.put("createdAt", m.getCreatedAt() != null ? m.getCreatedAt() : java.time.LocalDateTime.now().toString());
            return map;
        }).toList();
        return ResponseEntity.ok(blackoutList);
    }

    @PostMapping("/blackout")
    @PreAuthorize("hasAuthority('Manage Maintenance')")
    public ResponseEntity<Map<String, Object>> createBlackoutDate(
            @Valid @RequestBody BlackoutRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long resId = body.resourceId();
        String date = body.date().toString();
        String reason = body.reason().trim();

        MaintenanceRequest req = new MaintenanceRequest();
        req.setResourceId(resId);
        req.setStartDate(date.contains("T") ? date : date + "T00:00:00");
        req.setEndDate(date.contains("T") ? date : date + "T23:59:59");
        req.setReason(reason);
        req.setMaintenanceType("PREVENTIVE");
        req.setCost(0.0);

        MaintenanceResponse resp = maintenanceService.createMaintenance(req, user, user.getCommunity());
        Map<String, Object> map = new java.util.HashMap<>();
        map.put("id", resp.getId());
        map.put("resourceId", resp.getResourceId());
        map.put("date", date);
        map.put("reason", resp.getReason());
        map.put("createdAt", resp.getCreatedAt() != null ? resp.getCreatedAt() : java.time.LocalDateTime.now().toString());
        return ResponseEntity.status(HttpStatus.CREATED).body(map);
    }

    @DeleteMapping("/blackout/{id}")
    @PreAuthorize("hasAuthority('Manage Maintenance')")
    public ResponseEntity<Void> deleteBlackoutDate(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        maintenanceService.deleteMaintenance(id, communityId);
        return ResponseEntity.noContent().build();
    }

    // ── Coupons ──────────────────────────────────────────────────

    @GetMapping("/coupons")
    @PreAuthorize("hasAuthority('Manage Coupons')")
    public ResponseEntity<Page<CouponResponse>> getCoupons(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(couponService.getCoupons(communityId, boundedPage(page, size)));
    }

    @PostMapping("/coupons")
    @PreAuthorize("hasAuthority('Manage Coupons')")
    public ResponseEntity<CouponResponse> createCoupon(
            @Valid @RequestBody CouponRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(couponService.createCoupon(request, user.getCommunity()));
    }

    @GetMapping("/coupons/validate")
    @PreAuthorize("hasAuthority('View Resource Booking')")
    public ResponseEntity<CouponResponse> validateCoupon(
            @RequestParam String code,
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        return ResponseEntity.ok(couponService.validateCoupon(code));
    }

    // ── Paid Amenity Booking ─────────────────────────────────────

    @PostMapping("/bookings/{id}/confirm-payment")
    @PreAuthorize("hasAuthority('Manage Resource Booking')")
    public ResponseEntity<Map<String, Object>> confirmPayment(
            @PathVariable Long id,
            @Valid @RequestBody PaymentConfirmationRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        BigDecimal fee = body.fee();
        String note = body.note();
        com.manacommunity.api.booking.entity.ResourceBooking booking =
                bookingService.confirmBookingWithPayment(id, fee, note, communityId);
        return ResponseEntity.ok(Map.of(
                "bookingId", booking.getId(),
                "totalAmount", booking.getTotalAmount(),
                "paymentStatus", booking.getPaymentStatus(),
                "paymentNote", booking.getPaymentNote() != null ? booking.getPaymentNote() : ""
        ));
    }

    // ── Dashboard & Analytics ────────────────────────────────────

    @GetMapping("/dashboard")
    @PreAuthorize("hasAuthority('View Booking Analytics')")
    public ResponseEntity<DashboardStatsResponse> getDashboardStats(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(dashboardService.getDashboardStats(communityId));
    }

    @GetMapping("/analytics")
    @PreAuthorize("hasAuthority('View Booking Analytics')")
    public ResponseEntity<List<BookingAnalyticsResponse>> getAnalytics(
            @RequestParam String from,
            @RequestParam String to,
            @RequestParam(required = false) Long resourceId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return ResponseEntity.ok(dashboardService.getAnalytics(communityId, resourceId,
                LocalDate.parse(from), LocalDate.parse(to)));
    }

    private static PageRequest boundedPage(int page, int size) {
        if (page < 0 || size < 1) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "page must be non-negative and size must be positive");
        }
        return PageRequest.of(page, Math.min(size, 100));
    }
}
