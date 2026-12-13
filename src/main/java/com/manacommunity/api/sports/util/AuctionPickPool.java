package com.manacommunity.api.sports.util;

import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionSessionLog;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The queued players the next random draw may choose from. A passed player returns to the queue
 * under the rotation rule, so a plain random draw can call the same names again while others have
 * not been up at all. The draw is made among the players passed the fewest times since the last
 * reset, and never the one who has just been passed unless nobody else is left.
 */
public final class AuctionPickPool {

    private static final Pattern UNDONE_LOG = Pattern.compile("undoLogId=(\\d+)");

    private AuctionPickPool() {
    }

    /**
     * @param queued         the queued players, not empty
     * @param logsNewestFirst the auction's session log, newest entry first
     */
    public static List<SportsAuctionPlayer> candidates(List<SportsAuctionPlayer> queued,
                                                       List<SportsAuctionSessionLog> logsNewestFirst) {
        Map<Long, Integer> passes = new HashMap<>();
        Set<Long> undone = new HashSet<>();
        Long justPassed = null;
        boolean latestResultSeen = false;

        for (SportsAuctionSessionLog entry : logsNewestFirst) {
            String action = entry.getAction();
            if ("AUCTION_RESET".equals(action)) break;
            if ("PLAYER_UNDONE".equals(action)) {
                Matcher matcher = UNDONE_LOG.matcher(Objects.toString(entry.getNotes(), ""));
                if (matcher.find()) undone.add(Long.valueOf(matcher.group(1)));
                continue;
            }
            boolean passed = "PLAYER_PASSED".equals(action);
            if ((!passed && !"PLAYER_SOLD".equals(action)) || undone.contains(entry.getId())) continue;

            Long playerId = entry.getPlayer() != null ? entry.getPlayer().getId() : null;
            if (!latestResultSeen) {
                latestResultSeen = true;
                if (passed) justPassed = playerId;
            }
            if (passed && playerId != null) passes.merge(playerId, 1, Integer::sum);
        }

        List<SportsAuctionPlayer> pool = queued;
        if (justPassed != null && queued.size() > 1) {
            Long skip = justPassed;
            pool = queued.stream().filter(p -> !skip.equals(p.getId())).toList();
        }
        int fewest = pool.stream().mapToInt(p -> passes.getOrDefault(p.getId(), 0)).min().orElse(0);
        return pool.stream().filter(p -> passes.getOrDefault(p.getId(), 0) == fewest).toList();
    }
}
