package com.manacommunity.api.sports.dto;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.dto.*;

import jakarta.validation.constraints.NotNull;

public record SportsMatchResultRequest(
    @NotNull Long    matchId,
    Long             winnerTeamId,
    String           scoreTeamA,
    String           scoreTeamB,
    String           matchNotes,
    Integer          runsTeamA,
    Integer          runsTeamB,
    Integer          oversTeamA,
    Integer          oversTeamB,
    String           winnerName,
    String           winnerSide,
    Long             tossWinnerTeamId,
    String           tossDecision,
    String           oversTeamAStr,
    String           oversTeamBStr,
    Boolean          preserveDownstream
) {
    public SportsMatchResultRequest(
        Long matchId, Long winnerTeamId, String scoreTeamA, String scoreTeamB,
        String matchNotes, Integer runsTeamA, Integer runsTeamB, Integer oversTeamA, Integer oversTeamB
    ) {
        this(matchId, winnerTeamId, scoreTeamA, scoreTeamB, matchNotes, runsTeamA, runsTeamB, oversTeamA, oversTeamB, null, null, null, null, null, null, Boolean.FALSE);
    }

    public SportsMatchResultRequest(
        Long matchId, Long winnerTeamId, String scoreTeamA, String scoreTeamB,
        String matchNotes, Integer runsTeamA, Integer runsTeamB, Integer oversTeamA, Integer oversTeamB,
        String winnerName, String winnerSide
    ) {
        this(matchId, winnerTeamId, scoreTeamA, scoreTeamB, matchNotes, runsTeamA, runsTeamB, oversTeamA, oversTeamB, winnerName, winnerSide, null, null, null, null, Boolean.FALSE);
    }

    public SportsMatchResultRequest(
        Long matchId, Long winnerTeamId, String scoreTeamA, String scoreTeamB,
        String matchNotes, Integer runsTeamA, Integer runsTeamB, Integer oversTeamA, Integer oversTeamB,
        String winnerName, String winnerSide, Long tossWinnerTeamId, String tossDecision
    ) {
        this(matchId, winnerTeamId, scoreTeamA, scoreTeamB, matchNotes, runsTeamA, runsTeamB, oversTeamA, oversTeamB, winnerName, winnerSide, tossWinnerTeamId, tossDecision, null, null, Boolean.FALSE);
    }

    public SportsMatchResultRequest(
        Long matchId, Long winnerTeamId, String scoreTeamA, String scoreTeamB,
        String matchNotes, Integer runsTeamA, Integer runsTeamB, Integer oversTeamA, Integer oversTeamB,
        String winnerName, String winnerSide, Long tossWinnerTeamId, String tossDecision,
        String oversTeamAStr, String oversTeamBStr
    ) {
        this(matchId, winnerTeamId, scoreTeamA, scoreTeamB, matchNotes, runsTeamA, runsTeamB, oversTeamA, oversTeamB, winnerName, winnerSide, tossWinnerTeamId, tossDecision, oversTeamAStr, oversTeamBStr, Boolean.FALSE);
    }
}
