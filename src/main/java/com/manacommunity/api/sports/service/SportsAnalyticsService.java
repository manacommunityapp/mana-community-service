package com.manacommunity.api.sports.service;

import com.manacommunity.api.sports.dto.SportsAnalyticsResponse;
import com.manacommunity.api.user.model.AppUser;

import java.time.LocalDate;
import java.util.List;

public interface SportsAnalyticsService {
    SportsAnalyticsResponse getAnalytics(AppUser user, Long communityId);

    SportsAnalyticsResponse getAnalytics(AppUser user, Long communityId, Long sportId, LocalDate fromDate, LocalDate toDate);

    List<SportsAnalyticsResponse.EventReadinessMetric> getEventReadiness(AppUser user, Long communityId, Long sportId);

    SportsAnalyticsResponse.SchedulingAnalytics getSchedulingAnalytics(AppUser user, Long communityId, Long sportId);

    SportsAnalyticsResponse.CricketAnalyticsSummary getCricketAnalytics(AppUser user, Long communityId);

    SportsAnalyticsResponse.DashboardDataPayload getDashboardData(AppUser user, Long communityId);

    /**
     * Snapshot loader with an optional registration-row payload. When
     * {@code includeRegistrations} is false the response keeps every non-row
     * section (tournaments, events, matches, teams, stages, payments and partner
     * request counts) but omits the participant rows, which the paginated
     * {@code /registrations} endpoint and the {@code /summary} aggregates serve
     * instead.
     */
    SportsAnalyticsResponse.DashboardDataPayload getDashboardData(
            AppUser user, Long communityId, boolean includeRegistrations);

    SportsAnalyticsResponse.TournamentOverviewPayload getTournamentOverview(AppUser user, Long communityId, String sport);

    List<SportsAnalyticsResponse.StageDistributionItem> getStageDistribution(AppUser user, Long communityId, String sport);

    SportsAnalyticsResponse.TournamentEventProgress getEventTournamentProgress(AppUser user, Long communityId, Long eventId);

    SportsAnalyticsResponse.AnalyticsSummaryPayload getAnalyticsSummary(
            AppUser user,
            Long communityId,
            String sport,
            Long tournamentId,
            Integer year,
            String timeRange);

    SportsAnalyticsResponse.RegistrationPage getRegistrationPage(
            AppUser user,
            Long communityId,
            SportsAnalyticsResponse.RegistrationPageQuery query);
}
