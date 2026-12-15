package com.manacommunity.api.sports.controller;

import com.manacommunity.api.sports.dto.SportsAnalyticsResponse;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.service.SportsAnalyticsService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_ANALYTICS;

/**
 * Controller exposing comprehensive sports analytics endpoints.
 * Restricted strictly to Admin and Sports Admin roles via VIEW_SPORTS_ANALYTICS permission.
 */
@RestController
@RequestMapping("/api/sports/analytics")
@RequiredArgsConstructor
public class SportsAnalyticsController {

    private final SportsAnalyticsService analyticsService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @GetMapping
    public ResponseEntity<SportsAnalyticsResponse> getAnalytics(
            @RequestParam(required = false) Long sportId,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        validateDateRange(fromDate, toDate);
        AppUser user = loggedInUserService.resolve(principal);
        SportsAnalyticsResponse response = sportId == null && fromDate == null && toDate == null
                ? analyticsService.getAnalytics(user, communityId)
                : analyticsService.getAnalytics(user, communityId, sportId, fromDate, toDate);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/overview")
    public ResponseEntity<SportsAnalyticsResponse.OverviewMetrics> getOverview(
            @RequestParam(required = false) Long sportId,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        validateDateRange(fromDate, toDate);
        AppUser user = loggedInUserService.resolve(principal);
        SportsAnalyticsResponse response = sportId == null && fromDate == null && toDate == null
                ? analyticsService.getAnalytics(user, communityId)
                : analyticsService.getAnalytics(user, communityId, sportId, fromDate, toDate);
        return ResponseEntity.ok(response.overview());
    }

    @GetMapping("/readiness")
    public ResponseEntity<List<SportsAnalyticsResponse.EventReadinessMetric>> getReadiness(
            @RequestParam(required = false) Long sportId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(analyticsService.getEventReadiness(user, communityId, sportId));
    }

    @GetMapping("/scheduling")
    public ResponseEntity<SportsAnalyticsResponse.SchedulingAnalytics> getScheduling(
            @RequestParam(required = false) Long sportId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(analyticsService.getSchedulingAnalytics(user, communityId, sportId));
    }

    @GetMapping("/cricket")
    public ResponseEntity<SportsAnalyticsResponse.CricketAnalyticsSummary> getCricketAnalytics(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(analyticsService.getCricketAnalytics(user, communityId));
    }

    @GetMapping("/tournament-overview")
    public ResponseEntity<SportsAnalyticsResponse.TournamentOverviewPayload> getTournamentOverview(
            @RequestParam(required = false) String sport,
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(analyticsService.getTournamentOverview(user, communityId, sport));
    }

    @GetMapping("/stage-distribution")
    public ResponseEntity<List<SportsAnalyticsResponse.StageDistributionItem>> getStageDistribution(
            @RequestParam(required = false) String sport,
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(analyticsService.getStageDistribution(user, communityId, sport));
    }

    @GetMapping("/dashboard-data")
    public ResponseEntity<SportsAnalyticsResponse.DashboardDataPayload> getDashboardData(
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        AppUser user = loggedInUserService.resolve(principal);
        Long targetCommunityId = communityId != null ? communityId : principal.getCommunityId();
        return ResponseEntity.ok(analyticsService.getDashboardData(user, targetCommunityId));
    }

    private void validateDateRange(LocalDate fromDate, LocalDate toDate) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "fromDate must be on or before toDate");
        }
    }
}
