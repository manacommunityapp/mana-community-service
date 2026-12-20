package com.manacommunity.api.sports.dto;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.dto.BallEventResponse;


import java.util.List;

@lombok.Builder
public record SportsLiveMatchStateResponse(
    Long matchId,
    String status,
    Integer currentInnings,
    InningsState innings1,
    InningsState innings2,
    Long batsmanOnStrikeId,
    String batsmanOnStrikeName,
    Long batsmanNonStrikeId,
    String batsmanNonStrikeName,
    Long currentBowlerId,
    String currentBowlerName,
    List<BallEventResponse> recentBalls,
    String teamAName,
    String teamBName,
    String teamAColor,
    String teamBColor,
    Long teamAId,
    Long teamBId,
    Integer target,
    Integer oversLimit,
    Integer maxOversPerBowler,
    Integer ballsPerOver,
    Long tossWinnerTeamId,
    String tossDecision,
    Long matchVersion,
    Long scorerFencingToken,
    Boolean paused,
    String teamALogo,
    String teamBLogo,
    String teamACaptainName,
    String teamBCaptainName
) {
    public SportsLiveMatchStateResponse(
        Long matchId,
        String status,
        Integer currentInnings,
        InningsState innings1,
        InningsState innings2,
        Long batsmanOnStrikeId,
        String batsmanOnStrikeName,
        Long batsmanNonStrikeId,
        String batsmanNonStrikeName,
        Long currentBowlerId,
        String currentBowlerName,
        List<BallEventResponse> recentBalls,
        String teamAName,
        String teamBName,
        String teamAColor,
        String teamBColor,
        Long teamAId,
        Long teamBId,
        Integer target,
        Integer oversLimit,
        Integer maxOversPerBowler,
        Integer ballsPerOver,
        Long tossWinnerTeamId,
        String tossDecision,
        Long matchVersion,
        Long scorerFencingToken,
        Boolean paused,
        String teamALogo,
        String teamBLogo
    ) {
        this(matchId, status, currentInnings, innings1, innings2, batsmanOnStrikeId,
             batsmanOnStrikeName, batsmanNonStrikeId, batsmanNonStrikeName, currentBowlerId,
             currentBowlerName, recentBalls, teamAName, teamBName, teamAColor, teamBColor,
             teamAId, teamBId, target, oversLimit, maxOversPerBowler, ballsPerOver,
             tossWinnerTeamId, tossDecision, matchVersion, scorerFencingToken, paused,
             teamALogo, teamBLogo, null, null);
    }

    public SportsLiveMatchStateResponse(
        Long matchId,
        String status,
        Integer currentInnings,
        InningsState innings1,
        InningsState innings2,
        Long batsmanOnStrikeId,
        String batsmanOnStrikeName,
        Long batsmanNonStrikeId,
        String batsmanNonStrikeName,
        Long currentBowlerId,
        String currentBowlerName,
        List<BallEventResponse> recentBalls,
        String teamAName,
        String teamBName,
        String teamAColor,
        String teamBColor,
        Long teamAId,
        Long teamBId,
        Integer target,
        Integer oversLimit,
        Integer maxOversPerBowler,
        Integer ballsPerOver,
        Long tossWinnerTeamId,
        String tossDecision,
        Long matchVersion,
        Long scorerFencingToken
    ) {
        this(matchId, status, currentInnings, innings1, innings2, batsmanOnStrikeId,
             batsmanOnStrikeName, batsmanNonStrikeId, batsmanNonStrikeName, currentBowlerId,
             currentBowlerName, recentBalls, teamAName, teamBName, teamAColor, teamBColor,
             teamAId, teamBId, target, oversLimit, maxOversPerBowler, ballsPerOver,
             tossWinnerTeamId, tossDecision, matchVersion, scorerFencingToken, false, null, null);
    }

    public SportsLiveMatchStateResponse(
        Long matchId,
        String status,
        Integer currentInnings,
        InningsState innings1,
        InningsState innings2,
        Long batsmanOnStrikeId,
        String batsmanOnStrikeName,
        Long batsmanNonStrikeId,
        String batsmanNonStrikeName,
        Long currentBowlerId,
        String currentBowlerName,
        List<BallEventResponse> recentBalls,
        String teamAName,
        String teamBName,
        String teamAColor,
        String teamBColor,
        Long teamAId,
        Long teamBId,
        Integer target,
        Integer oversLimit,
        Integer maxOversPerBowler,
        Integer ballsPerOver,
        Long tossWinnerTeamId,
        String tossDecision
    ) {
        this(matchId, status, currentInnings, innings1, innings2, batsmanOnStrikeId,
             batsmanOnStrikeName, batsmanNonStrikeId, batsmanNonStrikeName, currentBowlerId,
             currentBowlerName, recentBalls, teamAName, teamBName, teamAColor, teamBColor,
             teamAId, teamBId, target, oversLimit, maxOversPerBowler, ballsPerOver,
             tossWinnerTeamId, tossDecision, null, null, false, null, null);
    }
    public record InningsState(
        Long battingTeamId,
        String battingTeamName,
        Integer totalRuns,
        Integer totalWickets,
        String totalOvers,
        String runRate,
        List<BatterState> batters,
        List<BowlerState> bowlers,
        List<String> thisOver
    ) {}

    public record BatterState(
        Long playerId,
        String playerName,
        Integer runs,
        Integer balls,
        Integer fours,
        Integer sixes,
        String strikeRate,
        Boolean isOut,
        String dismissalText
    ) {}

    public record BowlerState(
        Long playerId,
        String playerName,
        String overs,
        Integer runs,
        Integer wickets,
        Integer maidens,
        String economy,
        Integer dots
    ) {}
}
