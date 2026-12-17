package com.manacommunity.api.sports.util;

import com.manacommunity.api.sports.model.DismissalType;

import java.util.Set;

/**
 * The delivery rules shared by live scoring, the match state and the saved scorecard.
 * The web app applies the same rules, so change both together.
 */
public final class CricketScoringRules {

    public static final Set<String> EXTRAS_TYPES = Set.of("WIDE", "NO_BALL", "BYE", "LEG_BYE", "PENALTY");

    private CricketScoringRules() {}

    /** Wides and no-balls are bowled again; penalty runs are not a delivery at all. */
    public static boolean isLegalDelivery(String extrasType) {
        return extrasType == null
                || !("WIDE".equals(extrasType) || "NO_BALL".equals(extrasType) || "PENALTY".equals(extrasType));
    }

    public static boolean isFacedByBatter(String extrasType) {
        return isLegalDelivery(extrasType) || "NO_BALL".equals(extrasType);
    }

    /** Byes, leg byes and penalty runs are not charged to the bowler. */
    public static int runsConceded(Integer runsScored, String extrasType, Integer extrasRuns) {
        int runs = runsScored != null ? runsScored : 0;
        if ("WIDE".equals(extrasType) || "NO_BALL".equals(extrasType)) {
            runs += extrasRuns != null ? extrasRuns : 0;
        }
        return runs;
    }

    public static boolean isCreditedToBowler(DismissalType type) {
        return type != DismissalType.RUN_OUT
                && type != DismissalType.RETIRED_HURT
                && type != DismissalType.RETIRED_OUT
                && type != DismissalType.NOT_OUT;
    }
}
