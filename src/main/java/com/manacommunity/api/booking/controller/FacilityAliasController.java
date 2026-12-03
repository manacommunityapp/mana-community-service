package com.manacommunity.api.booking.controller;

import com.manacommunity.api.booking.dto.ResourceBookingRequest;
import com.manacommunity.api.booking.service.ResourceBookingService;
import com.manacommunity.api.booking.service.ResourceService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/facilities")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class FacilityAliasController {

    private final ResourceService resourceService;
    private final ResourceBookingService bookingService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ResponseEntity<?> listFacilities(
            @RequestParam(required = false) Long categoryId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(resourceService.getResources(communityId, categoryId));
    }

    @GetMapping("/{id}/slots")
    public ResponseEntity<?> getSlots(
            @PathVariable Long id,
            @RequestParam String date,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        resourceService.getResource(id, user.getCommunity().getId());
        LocalDate d = LocalDate.parse(date);
        return ResponseEntity.ok(bookingService.generateSlots(id, d));
    }

    @PostMapping("/book")
    public ResponseEntity<?> bookFacility(
            @Valid @RequestBody ResourceBookingRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(bookingService.createBooking(request, user, user.getCommunity()));
    }

    @GetMapping("/my-bookings")
    public ResponseEntity<?> myBookings(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(bookingService.getMyBookings(user.getId(), null, boundedPage(page, size)));
    }

    private static PageRequest boundedPage(int page, int size) {
        if (page < 0 || size < 1) throw new org.springframework.web.server.ResponseStatusException(
                HttpStatus.BAD_REQUEST, "page must be non-negative and size must be positive");
        return PageRequest.of(page, Math.min(size, 100));
    }
}
