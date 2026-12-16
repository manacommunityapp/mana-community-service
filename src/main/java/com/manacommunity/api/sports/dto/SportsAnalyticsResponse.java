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
            String venueCity,
            Integer minPlayers,
            Integer maxPlayers,
            Integer requiredTeams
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
            String registeredAt,
            String verifiedAt,
            Boolean lookingForPartner,
            String partnerConfirmationStatus
    ) {}

    public record DashboardPartnerRequestCountItem(
            Long eventId,
            int pendingRequests,
            int acceptedRequests,
            int declinedRequests,
            int cancelledRequests,
            int expiredRequests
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
            String markedByUserName,
            Long userId,
            Long familyMemberId
    ) {}

    public record DashboardScheduleConfigItem(
            Long id,
            Long eventId,
            String tournamentName,
            String sportName,
            String eventName,
            String startDate,
            String endDate,
            Integer matchDurationMinutes,
            Integer breakBetweenMatchesMinutes,
            Integer reserveDaysTotal,
            Integer reserveDaysUsed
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
            Long winnerTeamId,
            String umpires,
            boolean reserveDayMatch,
            Integer durationMinutes,
            Long venueId,
            Long stageId,
            String groupName,
            String startedAt,
            String completedAt
    ) {}

    public record DashboardStageItem(
            Long id,
            Long configId,
            Long eventId,
            String stageName,
            String stageType,
            Integer stageOrder,
            String stageStatus,
            String publicationStatus,
            String startDate,
            String endDate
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
            List<DashboardTeamItem> teams,
            List<DashboardStageItem> stages,
            List<DashboardPartnerRequestCountItem> partnerRequestCounts
    ) {}

    // ---- Tournament Progress & Event Tracking ----

    public record StageProgressCount(String key, String label, int count) {}

    public record TournamentProgressEventSummary(
            Long eventId,
            String eventName,
            String sport,
            String tournament,
            Long tournamentId,
            String status,
            String statusLabel,
            String currentStageKey,
            String currentStageLabel,
            String firstMatchAt,
            int totalMatches,
            int completedMatches,
            int liveMatches,
            int upcomingMatches,
            int progressPercent,
            int registeredCount,
            int confirmedCount,
            int pendingCount
    ) {}

    public record TournamentOverviewPayload(
            int totalEvents,
            int notStartedEvents,
            int inProgressEvents,
            int liveEvents,
            int completedEvents,
            int awaitingUpdateEvents,
            int cancelledEvents,
            int onHoldEvents,
            int activeStageEvents,
            String stageProgressSummary,
            List<StageProgressCount> stageProgressByStage,
            List<TournamentProgressEventSummary> events
    ) {}

    public record StageDistributionItem(
            String key,
            String label,
            int count,
            double percentage,
            List<Long> eventIds
    ) {}

    public record EventProgressFixture(
            Long id,
            Long configId,
            String stage,
            String status,
            String scheduledAt,
            String startedAt,
            String completedAt,
            String homeTeam,
            String awayTeam,
            String score,
            String winner,
            String venue,
            String groupName,
            boolean finalMatch,
            boolean completed
    ) {}

    public record EventProgressStage(
            Long id,
            Long configId,
            String stageName,
            String stageType,
            Integer stageOrder,
            String stageStatus,
            String publicationStatus,
            String startDate,
            String endDate,
            int totalMatches,
            int completedMatches,
            int liveMatches,
            int upcomingMatches,
            int progressPercent,
            String state
    ) {}

    public record EventProgressTeam(
            Long id,
            Long configId,
            String teamName,
            String captainName,
            List<String> players,
            int playerCount
    ) {}

    public record EventProgressStandingRow(
            int rank,
            String team,
            int played,
            int wins,
            int losses,
            int draws,
            int points,
            double pct,
            List<String> form
    ) {}

    public record EventProgressStandingGroup(
            String group,
            List<EventProgressStandingRow> rows
    ) {}

    public record EventProgressTimelineItem(
            String id,
            String title,
            String detail,
            String timestamp,
            String state
    ) {}

    public record TournamentEventProgress(
            Long eventId,
            String eventName,
            String sport,
            String tournament,
            Long tournamentId,
            String status,
            String statusLabel,
            String currentStageKey,
            String currentStageLabel,
            String firstMatchAt,
            int registeredCount,
            int confirmedCount,
            int pendingCount,
            int totalMatches,
            int completedMatches,
            int liveMatches,
            int upcomingMatches,
            int progressPercent,
            String champion,
            String runnerUp,
            List<EventProgressStage> stages,
            List<EventProgressFixture> fixtures,
            List<EventProgressFixture> results,
            List<EventProgressTeam> teams,
            List<EventProgressStandingGroup> standings,
            List<EventProgressTimelineItem> timeline
    ) {}

    // ---- Phase 2: summary aggregates and server-side pagination ----

    /** Pagination metadata for page-based list endpoints. Pages are 1-based. */
    public record PageMeta(
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean hasNext,
            boolean hasPrevious
    ) {
        public static PageMeta of(int page, int size, long totalElements) {
            int safeSize = Math.max(size, 1);
            int totalPages = (int) Math.ceil(totalElements / (double) safeSize);
            return new PageMeta(page, safeSize, totalElements, totalPages, page < totalPages, page > 1);
        }
    }

    /** A single server-paginated registrations page. */
    public record RegistrationPage(
            List<RegistrationPageRow> content,
            PageMeta meta
    ) {}

    /** Participant row with display labels resolved server-side for the players table. */
    public record RegistrationPageRow(
            Long id,
            Long eventId,
            String eventName,
            String sport,
            Long tournamentId,
            String tournament,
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
            String registeredAt,
            String verifiedAt,
            Boolean lookingForPartner,
            String partnerConfirmationStatus
    ) {}

    /** Server-side filters, sorting and window for the registrations page endpoint. */
    public record RegistrationPageQuery(
            Long eventId,
            Long tournamentId,
            String sport,
            List<String> statuses,
            String search,
            String sortBy,
            String sortDirection,
            int page,
            int size,
            Integer year,
            String timeRange
    ) {}

    public record DemographicCount(String key, int count) {}

    /** Per-event partner matching counts derived without shipping participant rows. */
    public record EventPartnerSummary(
            Long eventId,
            int matched,
            int awaiting,
            int unmatched,
            int declined
    ) {}

    public record RegistrationTrendPoint(String month, int registrations, int players) {}

    public record SportRegistrationSummary(
            Long sportId,
            String sportName,
            String icon,
            int eventCount,
            int registrations,
            int confirmed
    ) {}

    public record TournamentRegistrationSummary(
            Long id,
            String name,
            String status,
            String startDate,
            String endDate,
            int eventCount,
            int registrations,
            int confirmed,
            int pending,
            int registeredUsers,
            List<String> sports
    ) {}

    public record EventRegistrationSummary(
            Long id,
            String name,
            Long tournamentId,
            String sport,
            String status,
            int registered,
            int confirmed,
            int pending
    ) {}

    /**
     * Registration-derived aggregates used by the dashboard charts and tables.
     * Contains no participant rows, so it stays small even for large communities.
     */
    public record RegistrationAggregates(
            long totalRegistrations,
            long confirmedRegistrations,
            long pendingRegistrations,
            long uniqueParticipants,
            List<RegistrationStatusMetric> statusCounts,
            List<DemographicCount> genders,
            List<DemographicCount> ageGroups,
            List<DemographicCount> flats,
            List<SportRegistrationSummary> sports,
            List<TournamentRegistrationSummary> tournaments,
            List<EventRegistrationSummary> events,
            List<RegistrationTrendPoint> monthlyTrend,
            List<EventPartnerSummary> partnerByEvent
    ) {}

    /** Lightweight analytics summary: aggregates only, no registration row payloads. */
    public record AnalyticsSummaryPayload(
            RegistrationAggregates registrationAggregates,
            int totalEvents,
            int totalTournaments,
            String generatedAt
    ) {}
}
