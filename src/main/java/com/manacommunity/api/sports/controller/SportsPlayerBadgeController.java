package com.manacommunity.api.sports.controller;

import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.service.SportsBadgeService;
import com.manacommunity.api.sports.service.SportsBadgeService.BadgeDto;
import com.manacommunity.api.sports.service.SportsBadgeService.PlayerProfileDto;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MAIN;

@RestController
@RequestMapping("/api/sports/badge")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class SportsPlayerBadgeController {

    private final SportsBadgeService badgeService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @GetMapping("/badges")
    public ResponseEntity<List<BadgeDto>> getAllBadges(@AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        return ResponseEntity.ok(badgeService.getCatalog());
    }

    @GetMapping("/players/me")
    public ResponseEntity<PlayerProfileDto> getMyProfile(@AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        Long userId = loggedInUserService.resolveContext(principal).userId();
        return ResponseEntity.ok(badgeService.getPlayerProfile(userId));
    }

    @GetMapping("/players/{userId}")
    public ResponseEntity<PlayerProfileDto> getPlayerProfile(
            @PathVariable Long userId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        return ResponseEntity.ok(badgeService.getPlayerProfile(userId));
    }
}
