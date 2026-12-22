package com.manacommunity.api.wellness.controller;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.wellness.service.WellnessPlanService;
import com.manacommunity.api.wellness.service.WellnessPlanService.*;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Goals, weekly trend and provider booking for the Wellness screens. */
@RestController
@RequestMapping("/api/wellness")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class WellnessPlanController {

    private final WellnessPlanService service;

    @GetMapping("/goals")
    public Goals goals(@AuthenticationPrincipal UserPrincipal principal) {
        return service.goals(principal.getId());
    }

    @GetMapping("/accountability/partners")
    public List<Partner> partners(@AuthenticationPrincipal UserPrincipal principal) {
        return service.partners(principal.getId());
    }

    @GetMapping("/summary/weekly")
    public WeeklyTrend weekly(@AuthenticationPrincipal UserPrincipal principal) {
        return service.weekly(principal.getId());
    }

    @GetMapping("/providers/{providerId}/slots")
    public List<Slot> slots(@PathVariable Long providerId,
                            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                            @AuthenticationPrincipal UserPrincipal principal) {
        return service.slots(providerId, date, principal.getCommunityId());
    }

    @PostMapping("/appointments")
    public ResponseEntity<Booking> book(@RequestBody BookingRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.book(principal.getId(), principal.getCommunityId(), request));
    }
}
