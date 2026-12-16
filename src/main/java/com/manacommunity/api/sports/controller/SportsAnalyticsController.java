package com.manacommunity.api.sports.controller;

import com.manacommunity.api.sports.dto.SportsAnalyticsResponse;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.service.SportsAnalyticsService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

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
            @RequestParam(defaultValue = "true") boolean includeRegistrations,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        AppUser user = loggedInUserService.resolve(principal);
        Long targetCommunityId = communityId != null ? communityId : principal.getCommunityId();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(analyticsService.getDashboardData(user, targetCommunityId, includeRegistrations));
    }

    @GetMapping("/registrations")
    public ResponseEntity<SportsAnalyticsResponse.RegistrationPage> getRegistrationPage(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(required = false) Long eventId,
            @RequestParam(required = false) Long tournamentId,
            @RequestParam(required = false) String sport,
            @RequestParam(required = false) String status,
            @RequestParam(name = "q", required = false) String search,
            @RequestParam(defaultValue = "registeredAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDirection,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) String timeRange,
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        AppUser user = loggedInUserService.resolve(principal);
        Long targetCommunityId = communityId != null ? communityId : principal.getCommunityId();
        if (page < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be at least 1");
        }
        if (size < 1 || size > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "size must be between 1 and 200");
        }
        validateYearAndRange(year, timeRange);
        SportsAnalyticsResponse.RegistrationPageQuery query = new SportsAnalyticsResponse.RegistrationPageQuery(
                eventId,
                tournamentId,
                sport,
                parseStatuses(status),
                search,
                validateSortField(sortBy),
                "asc".equalsIgnoreCase(sortDirection) ? "asc" : "desc",
                page,
                size,
                year,
                timeRange);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(analyticsService.getRegistrationPage(user, targetCommunityId, query));
    }

    @GetMapping("/summary")
    public ResponseEntity<SportsAnalyticsResponse.AnalyticsSummaryPayload> getSummary(
            @RequestParam(required = false) String sport,
            @RequestParam(required = false) Long tournamentId,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) String timeRange,
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_ANALYTICS);
        AppUser user = loggedInUserService.resolve(principal);
        Long targetCommunityId = communityId != null ? communityId : principal.getCommunityId();
        validateYearAndRange(year, timeRange);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(analyticsService.getAnalyticsSummary(
                        user, targetCommunityId, sport, tournamentId, year, timeRange));
    }

    private static void validateYearAndRange(Integer year, String timeRange) {
        if (year != null && (year < 1900 || year > 2200)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "year is out of range");
        }
        if (timeRange != null && !timeRange.isBlank()
                && !Set.of("ALL", "THIS_YEAR", "LAST_30_DAYS").contains(timeRange.trim().toUpperCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported timeRange: " + timeRange);
        }
    }

    private static List<String> parseStatuses(String status) {
        if (status == null || status.isBlank() || "ACTIVE".equalsIgnoreCase(status.trim())) {
            return List.of("PENDING", "REGISTERED", "CONFIRMED");
        }
        if ("ALL".equalsIgnoreCase(status.trim())) {
            return List.of();
        }
        LinkedHashSet<String> parsed = new LinkedHashSet<>();
        for (String token : status.split(",")) {
            String value = token.trim().toUpperCase(Locale.ROOT);
            if (value.isEmpty()) continue;
            try {
                parsed.add(SportsEventRegistration.RegistrationStatus.valueOf(value).name());
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown registration status: " + token.trim());
            }
        }
        return parsed.isEmpty() ? List.of("PENDING", "REGISTERED", "CONFIRMED") : List.copyOf(parsed);
    }

    private static String validateSortField(String sortBy) {
        String normalized = sortBy == null || sortBy.isBlank() ? "registeredAt" : sortBy.trim();
        if (!Set.of("registeredAt", "name", "event", "status").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported sort field: " + sortBy);
        }
        return normalized;
    }

    private void validateDateRange(LocalDate fromDate, LocalDate toDate) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "fromDate must be on or before toDate");
        }
    }
}
