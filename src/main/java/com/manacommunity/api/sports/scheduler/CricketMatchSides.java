package com.manacommunity.api.sports.scheduler;

/** Which side bats in which innings, from the toss. */
final class CricketMatchSides {

    private CricketMatchSides() {}

    static boolean isTeamABatting(SportsTournamentMatch match, int inningsNumber) {
        if (match.getTeamA() == null || match.getTeamB() == null) {
            return inningsNumber == 1;
        }

        boolean teamAWonToss = match.getTossWinner() != null
                && match.getTossWinner().getId().equals(match.getTeamA().getId());
        boolean teamBWonToss = match.getTossWinner() != null
                && match.getTossWinner().getId().equals(match.getTeamB().getId());

        boolean tossWinnerChoseToBat = match.getTossDecision() == null
                || "BAT".equalsIgnoreCase(match.getTossDecision())
                || "BATTING".equalsIgnoreCase(match.getTossDecision());

        boolean teamABattedFirst;
        if (teamAWonToss) {
            teamABattedFirst = tossWinnerChoseToBat;
        } else if (teamBWonToss) {
            teamABattedFirst = !tossWinnerChoseToBat;
        } else {
            teamABattedFirst = true; // default: Team A bats first
        }

        return inningsNumber == 1 ? teamABattedFirst : !teamABattedFirst;
    }
}
