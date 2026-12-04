package com.manacommunity.api.sportsops.controller;

import com.manacommunity.api.sportsops.entity.CourtSlotWaitlist;
import com.manacommunity.api.sportsops.service.WaitlistService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/sports-ops/waitlist")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class WaitlistController {
    private final WaitlistService service;

    @GetMapping("/booking/{bookingId}")
    public List<CourtSlotWaitlist> byBooking(@AuthenticationPrincipal UserPrincipal principal,
                                             @PathVariable Long bookingId) {
        UserPrincipal actor = requirePrincipal(principal);
        return service.listByBooking(actor.getCommunityId(), bookingId);
    }

    @GetMapping("/my")
    public List<CourtSlotWaitlist> mine(@AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        return service.listByUser(actor.getCommunityId(), actor.getUserId());
    }

    @PostMapping
    public CourtSlotWaitlist add(@AuthenticationPrincipal UserPrincipal principal,
                                 @RequestBody CourtSlotWaitlist entry) {
        UserPrincipal actor = requirePrincipal(principal);
        entry.setCommunityId(actor.getCommunityId());
        entry.setUserId(actor.getUserId());
        return service.add(entry);
    }

    @PutMapping("/{id}/notify")
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','STAFF','FACILITY_MANAGER','SUPER_ADMIN')")
    public CourtSlotWaitlist markNotified(@AuthenticationPrincipal UserPrincipal principal,
                                          @PathVariable Long id) {
        UserPrincipal actor = requirePrincipal(principal);
        return service.markNotified(actor.getCommunityId(), id);
    }

    private UserPrincipal requirePrincipal(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required");
        }
        return principal;
    }
}
