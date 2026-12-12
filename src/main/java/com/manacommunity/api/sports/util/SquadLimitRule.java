package com.manacommunity.api.sports.util;

import java.util.Collection;

/**
 * The auction's squad limit: every team is filled to the limit first, and only once all teams
 * have reached it may any team buy extra players.
 */
public final class SquadLimitRule {

    private SquadLimitRule() {
    }

    /** True when the limit is on. A missing or non-positive limit means no limit. */
    public static boolean isActive(Integer limit) {
        return limit != null && limit > 0;
    }

    /** How many of the other teams are still below the limit. */
    public static long teamsStillBelow(int limit, Collection<Long> otherTeamsPlayerCounts) {
        return otherTeamsPlayerCounts.stream().filter(count -> count < limit).count();
    }

    /**
     * Whether a team that already has {@code teamPlayerCount} players has to wait: it is at the
     * limit and at least one other team is not.
     */
    public static boolean mustWait(Integer limit, long teamPlayerCount, Collection<Long> otherTeamsPlayerCounts) {
        return isActive(limit) && teamPlayerCount >= limit && teamsStillBelow(limit, otherTeamsPlayerCounts) > 0;
    }

    /** @param teamsBelow the other teams still below the limit, each as "Name (players so far)" */
    public static String message(int limit, java.util.List<String> teamsBelow) {
        return "Squad limit reached: every team must have " + limit + " players before extra players can be auctioned."
                + " Still below " + limit + ": " + String.join(", ", teamsBelow) + ".";
    }
}
