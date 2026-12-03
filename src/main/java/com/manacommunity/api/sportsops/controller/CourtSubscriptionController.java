package com.manacommunity.api.sportsops.controller;

import com.manacommunity.api.sportsops.entity.CourtSlotSubscription;
import com.manacommunity.api.sportsops.service.CourtSubscriptionService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/sports-ops/subscriptions")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class CourtSubscriptionController {
    private final CourtSubscriptionService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','STAFF','FACILITY_MANAGER','SUPER_ADMIN')")
    public List<CourtSlotSubscription> list(@AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        return service.list(actor.getCommunityId());
    }

    @GetMapping("/my")
    public List<CourtSlotSubscription> mine(@AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        return service.listByUser(actor.getCommunityId(), actor.getUserId());
    }

    @PostMapping
    public CourtSlotSubscription create(@AuthenticationPrincipal UserPrincipal principal,
                                        @RequestBody CourtSlotSubscription sub) {
        UserPrincipal actor = requirePrincipal(principal);
        sub.setCommunityId(actor.getCommunityId());
        sub.setUserId(actor.getUserId());
        return service.create(sub);
    }

    @PutMapping("/{id}/cancel")
    public CourtSlotSubscription cancel(@AuthenticationPrincipal UserPrincipal principal,
                                        @PathVariable Long id) {
        UserPrincipal actor = requirePrincipal(principal);
        boolean isAdmin = actor.getAuthorities().stream()
            .map(a -> a.getAuthority())
            .anyMatch(r -> "ROLE_ADMIN".equals(r) || "ROLE_SOCIETY_ADMIN".equals(r)
                || "ROLE_FACILITY_MANAGER".equals(r) || "ROLE_SUPER_ADMIN".equals(r));
        return service.cancel(actor.getCommunityId(), id, actor.getUserId(), isAdmin);
    }

    private UserPrincipal requirePrincipal(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required");
        }
        return principal;
    }
}
