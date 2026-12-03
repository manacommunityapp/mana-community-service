package com.manacommunity.api.sportsops.controller;

import com.manacommunity.api.sportsops.entity.PlayerRating;
import com.manacommunity.api.sportsops.service.PlayerRatingService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/sports-ops/ratings")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class PlayerRatingController {
    private final PlayerRatingService service;

    @GetMapping
    public List<PlayerRating> listAll(@AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        return service.listAll(actor.getCommunityId());
    }

    @GetMapping("/user/{userId}")
    public List<PlayerRating> listForUser(@AuthenticationPrincipal UserPrincipal principal,
                                          @PathVariable Long userId) {
        UserPrincipal actor = requirePrincipal(principal);
        return service.listForUser(actor.getCommunityId(), userId);
    }

    @GetMapping("/user/{userId}/average")
    public Map<String, Object> average(@AuthenticationPrincipal UserPrincipal principal,
                                       @PathVariable Long userId) {
        UserPrincipal actor = requirePrincipal(principal);
        return Map.of("userId", userId, "average", service.averageRating(actor.getCommunityId(), userId));
    }

    @PostMapping
    public PlayerRating rate(@AuthenticationPrincipal UserPrincipal principal,
                             @RequestBody PlayerRating rating) {
        UserPrincipal actor = requirePrincipal(principal);
        rating.setCommunityId(actor.getCommunityId());
        rating.setRatedBy(actor.getUserId());
        return service.rate(rating);
    }

    private UserPrincipal requirePrincipal(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required");
        }
        return principal;
    }
}
