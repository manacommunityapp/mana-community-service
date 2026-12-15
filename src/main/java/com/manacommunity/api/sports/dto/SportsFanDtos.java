package com.manacommunity.api.sports.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;

public final class SportsFanDtos {

    private SportsFanDtos() {}

    public record FanPickRequest(
            @NotNull Long matchId,
            @NotBlank String pickedSide, // "TEAM_A" or "TEAM_B"
            boolean powerPick,
            String playerPick,
            String scoreCall,
            String pollAnswer
    ) {}

    public record FanPickResponse(
            Long id,
            Long matchId,
            String matchTitle,
            String tournamentName,
            String pickedSide,
            Long pickedTeamId,
            String pickedTeamName,
            boolean powerPick,
            String playerPick,
            String scoreCall,
            String pollAnswer,
            String status,
            int pointsAwarded,
            LocalDateTime createdAt,
            LocalDateTime resolvedAt
    ) {}

    public record MatchPollOptionResult(
            String option,
            int votes,
            int percent
    ) {}

    public record MatchPollResponse(
            String question,
            List<MatchPollOptionResult> options,
            int totalVotes,
            String myVote,
            boolean custom
    ) {}

    public record MatchPollUpsertRequest(
            @NotBlank String question,
            @NotEmpty List<String> options
    ) {}

    public record MatchPollVoteRequest(
            @NotBlank String selectedOption
    ) {}

    public record FanMatchCardResponse(
            Long matchId,
            String tournamentName,
            String sportName,
            String sportIcon,
            String roundLabel,
            Long teamAId,
            String teamAName,
            Long teamBId,
            String teamBName,
            LocalDateTime scheduledAt,
            String status,
            String winnerSide,
            String winnerName,
            String scoreTeamA,
            String scoreTeamB,
            int totalPicks,
            int teamAPicks,
            int teamBPicks,
            int teamAPercent,
            int teamBPercent,
            int powerPickCount,
            boolean canPick,
            FanPickResponse myPick,
            MatchPollResponse matchPoll
    ) {}

    public record FanBadgeResponse(
            String badgeCode,
            String badgeName,
            String badgeDescription,
            String badgeIcon,
            String rarity,
            boolean earned,
            LocalDateTime earnedAt
    ) {}

    public record FanLeaderboardEntryResponse(
            int rank,
            Long userId,
            String userName,
            String flatNo,
            int totalPoints,
            int totalPicks,
            int correctPicks,
            double accuracyPct,
            int currentStreak,
            int bestStreak,
            int powerPicksWon,
            List<FanBadgeResponse> badges,
            boolean currentUser
    ) {}

    public record FanProfileResponse(
            int rank,
            int totalFans,
            int totalPoints,
            int totalPicks,
            int correctPicks,
            double accuracyPct,
            int currentStreak,
            int bestStreak,
            int powerPicksUsedThisWeek,
            int powerPicksRemainingThisWeek,
            int powerPicksWon,
            List<FanBadgeResponse> badges,
            List<FanPickResponse> recentPicks
    ) {}
}
