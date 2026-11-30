package com.manacommunity.api.sports.controller;
import com.manacommunity.api.sports.dto.SportsDashboardResponse.*;

import com.manacommunity.api.dto.NotificationResponse;
import com.manacommunity.api.sports.dto.SportsDashboardResponse;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.service.SportsDashboardService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MAIN;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MENU;

@RestController
@RequestMapping("/api/sports/dashboard")
@RequiredArgsConstructor
public class SportsDashboardController {

    private final SportsDashboardService dashboardService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;
    private final NotificationManagementService notificationService;

    @GetMapping("/all")
    public ResponseEntity<SportsDashboardResponse> getAll(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN, VIEW_SPORTS_MENU);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(dashboardService.getAll(user));
    }

    @GetMapping("/stats")
    public ResponseEntity<Stats> getStats(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(dashboardService.getStats(user));
    }

    @GetMapping({"/upcoming", "/upcoming-events"})
    public ResponseEntity<List<UpcomingEvent>> getUpcomingEvents(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(dashboardService.getUpcomingEvents(user));
    }

    @GetMapping("/open-tournaments")
    public ResponseEntity<List<TournamentCard>> getOpenTournaments(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(dashboardService.getOpenTournaments(user));
    }

    @GetMapping("/closed-tournaments")
    public ResponseEntity<List<TournamentCard>> getClosedTournaments(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(dashboardService.getClosedTournaments(user));
    }

    @GetMapping("/completed-tournaments")
    public ResponseEntity<List<TournamentCard>> getCompletedTournaments(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(dashboardService.getCompletedTournaments(user));
    }

    @GetMapping("/my-registrations")
    public ResponseEntity<List<MyRegistration>> getMyRegistrations(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(dashboardService.getMyRegistrations(user));
    }

    @GetMapping("/notifications")
    public ResponseEntity<List<NotificationResponse>> getDashboardNotifications(
            @AuthenticationPrincipal UserPrincipal principal) {
        // Fetch top 4 active notifications for the logged-in user
        Page<NotificationResponse> page = notificationService.getUserNotifications(principal.getId(), 0, 4);
        return ResponseEntity.ok(page.getContent());
    }
}
