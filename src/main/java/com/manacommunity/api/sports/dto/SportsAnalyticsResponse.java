package com.manacommunity.api.sports.dto;

import java.util.List;

/**
 * Data Transfer Object representing comprehensive sports analytics metrics.
 * Restricted to Admin and Sports Admin roles.
 */
public record SportsAnalyticsResponse(
        OverviewMetrics overview,
        List<SportParticipationMetric> sportParticipation,
        List<RegistrationStatusMetric> registrationStatuses,
        GenderBreakdown genderBreakdown,
        AgeGroupBreakdown ageGroupBreakdown,
        List<TournamentMetric> topTournaments,
        List<VenueUtilizationMetric> venueUtilization,
        AuctionAnalytics auctionSummary
) {

    public record OverviewMetrics(
            long totalTournaments,
            long activeTournaments,
            long totalEvents,
            long activeEvents,
            long totalRegistrations,
            long confirmedRegistrations,
            long pendingRegistrations,
            long uniqueParticipants,
            long totalVenues
    ) {}

    public record SportParticipationMetric(
            Long sportId,
            String sportName,
            String icon,
            long eventCount,
            long totalRegistrations,
            long confirmedRegistrations
    ) {}

    public record RegistrationStatusMetric(
            String status,
            long count,
            double percentage
    ) {}

    public record GenderBreakdown(
            long maleCount,
            long femaleCount,
            long otherCount,
            double malePercentage,
            double femalePercentage
    ) {}

    public record AgeGroupBreakdown(
            long kidsUnder12,
            long youth13To19,
            long adults20To50,
            long seniorsAbove50
    ) {}

    public record TournamentMetric(
            Long tournamentId,
            String tournamentName,
            String status,
            int maxParticipants,
            long totalRegistrations,
            long confirmedRegistrations,
            double occupancyPercentage
    ) {}

    public record VenueUtilizationMetric(
            Long venueId,
            String venueName,
            long eventCount,
            long courtCount
    ) {}

    public record AuctionAnalytics(
            long totalAuctionConfigs,
            long totalAuctionTeams,
            long totalAuctionPlayers,
            long totalBudgetAllocated,
            long totalBudgetSpent
    ) {}

    public record EventReadinessMetric(
            Long eventId,
            String eventName,
            String sportName,
            String status,
            boolean venueAssigned,
            String venueName,
            int targetCapacity,
            long confirmedRegistrations,
            long pendingRegistrations,
            int gap,
            int progressPercent,
            String readinessStatus,
            List<String> missingChecks
    ) {}

    public record StageSchedulingMetric(
            String stage,
            long totalMatches,
            long completedMatches,
            long liveMatches,
            long scheduledMatches,
            long pendingResults
    ) {}

    public record SchedulingAnalytics(
            long totalMatches,
            long scheduledMatches,
            long liveMatches,
            long completedMatches,
            long rescheduledMatches,
            long pendingResults,
            List<StageSchedulingMetric> stageBreakdown
    ) {}

    public record CricketBatsmanMetric(
            int rank,
            String playerName,
            String teamName,
            int matches,
            int innings,
            int runs,
            int balls,
            int fours,
            int sixes,
            int highestScore,
            double average,
            double strikeRate,
            int hundreds,
            int fifties
    ) {}

    public record CricketBowlerMetric(
            int rank,
            String playerName,
            String teamName,
            int matches,
            double overs,
            int runsConceded,
            int wickets,
            double average,
            double economy,
            double strikeRate,
            String bestFigures
    ) {}

    public record CricketAnalyticsSummary(
            long totalScorecards,
            List<CricketBatsmanMetric> battingLeaderboard,
            List<CricketBowlerMetric> bowlingLeaderboard
    ) {}
}
