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

    /** Maximum squad size per team given total teams and total auctionable players. */
    public static long maxSquadSize(int totalTeams, int totalPlayers) {
        if (totalTeams <= 0 || totalPlayers <= 0) {
            return 0L;
        }
        return (long) Math.ceil((double) totalPlayers / totalTeams);
    }

    /**
     * Minimum purse a team must keep in reserve after winning the current player so it can still
     * buy its remaining mandatory {@code squadLimit} slots at {@code minBasePrice}.
     * On the team's last required player ({@code acquiredPlayers == squadLimit - 1}), returns {@code 0}.
     */
    public static long mandatoryReserveForRemainingSlots(Integer squadLimit, long acquiredPlayers, int minBasePrice) {
        if (!isActive(squadLimit) || minBasePrice <= 0 || acquiredPlayers >= squadLimit) {
            return 0L;
        }
        long remainingAfterThis = Math.max(0L, squadLimit - acquiredPlayers - 1);
        return remainingAfterThis * minBasePrice;
    }

    /** Maximum amount a team can bid/spend on the current player given config rules and budget. */
    public static long maxBidAllowed(long availableBudget, Integer squadLimit, long acquiredPlayers,
                                     long maxSquadSize, int minBasePrice) {
        if (maxSquadSize > 0 && acquiredPlayers >= maxSquadSize) {
            return 0L;
        }
        long reserve = mandatoryReserveForRemainingSlots(squadLimit, acquiredPlayers, minBasePrice);
        return Math.max(0L, availableBudget - reserve);
    }
}
