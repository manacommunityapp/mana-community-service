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
            Long playerId,
            String playerName,
            String teamName,
            int matches,
            int innings,
            int notOuts,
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
            Long playerId,
            String playerName,
            String teamName,
            int matches,
            double overs,
            int maidens,
            int runsConceded,
            int wickets,
            double average,
            double economy,
            double strikeRate,
            String bestFigures
    ) {}

    public record CricketPlayerRankingMetric(
            int rank,
            Long playerId,
            String playerName,
            String teamName,
            int score,
            int matches,
            int momCount
    ) {}

    public record CricketPerformanceMetric(
            String playerName,
            int matches,
            int battingIdx,
            int bowlingIdx,
            int allRounderIdx
    ) {}

    public record CricketMatchSummaryMetric(
            Long matchId,
            String team1Name,
            int team1Runs,
            int team1Wickets,
            String team1Overs,
            String team2Name,
            int team2Runs,
            int team2Wickets,
            String team2Overs,
            String result,
            String momPlayerName
    ) {}

    public record CricketAnalyticsSummary(
            long totalScorecards,
            List<CricketBatsmanMetric> battingLeaderboard,
            List<CricketBowlerMetric> bowlingLeaderboard,
            List<CricketPlayerRankingMetric> playerRankings,
            List<CricketPerformanceMetric> performanceIndices,
            List<CricketMatchSummaryMetric> recentMatches
    ) {}

    public record DashboardTournamentItem(
            Long id,
            String name,
            String registrationStatus,
            Integer maxParticipants,
            String eventDateStart,
            String eventDateEnd
    ) {}

    public record DashboardEventItem(
            Long id,
            String name,
            String eventDateStart,
            String eventDateEnd,
            List<String> format,
            String tournamentType,
            String gender,
            Integer minAge,
            Integer maxAge,
            Integer maxParticipants,
            String registrationStatus,
            String auctionStatus,
            String sportName,
            Long tournamentId,
            String venueName,
            String venueCity
    ) {}

    public record DashboardRegistrationItem(
            Long id,
            Long eventId,
            Long userId,
            Long familyMemberId,
            String participantName,
            String gender,
            Integer age,
            String categoryName,
            String flatNumber,
            String relation,
            String role,
            String status,
            String registeredAt
    ) {}

    public record DashboardPaymentItem(
            Long id,
            Long tournamentId,
            String tournamentName,
            String playerKey,
            String playerName,
            String flatNumber,
            String paymentStatus,
            double amount,
            String paymentMode,
            String transactionRef,
            String paidAt,
            String markedByUserName
    ) {}

    public record DashboardScheduleConfigItem(
            Long id,
            Long eventId,
            String tournamentName,
            String sportName,
            String eventName
    ) {}

    public record DashboardMatchItem(
            Long id,
            Long configId,
            String stage,
            String status,
            String scheduledAt,
            String homeTeam,
            String awayTeam,
            String scoreTeamA,
            String scoreTeamB,
            String winnerName,
            String winnerSide,
            String venueName,
            Long teamAId,
            Long teamBId,
            Long winnerTeamId
    ) {}

    public record DashboardTeamItem(
            Long id,
            Long configId,
            String tournamentName,
            String eventName,
            String sportName,
            String teamName,
            String captainName,
            List<String> players
    ) {}

    public record DashboardDataPayload(
            List<DashboardTournamentItem> tournaments,
            List<DashboardEventItem> events,
            List<DashboardRegistrationItem> registrations,
            List<DashboardPaymentItem> payments,
            List<DashboardScheduleConfigItem> scheduleConfigs,
            List<DashboardMatchItem> matches,
            List<DashboardTeamItem> teams
    ) {}
}
