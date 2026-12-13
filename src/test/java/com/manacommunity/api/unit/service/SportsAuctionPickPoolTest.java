package com.manacommunity.api.unit.service;

import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionSessionLog;
import com.manacommunity.api.sports.util.AuctionPickPool;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("AuctionPickPool: passed players wait for the others")
class SportsAuctionPickPoolTest {

    private final SportsAuctionPlayer a = player(1L);
    private final SportsAuctionPlayer b = player(2L);
    private final SportsAuctionPlayer c = player(3L);

    @Test
    void everyoneIsACandidateBeforeAnyPass() {
        assertThat(AuctionPickPool.candidates(List.of(a, b, c), List.of())).containsExactly(a, b, c);
    }

    @Test
    void aPassedPlayerIsHeldBackUntilTheOthersHaveHadATurn() {
        var logs = List.of(log(20L, "PLAYER_SOLD", player(9L), null), log(10L, "PLAYER_PASSED", a, null));
        assertThat(AuctionPickPool.candidates(List.of(a, b, c), logs)).containsExactly(b, c);
    }

    @Test
    void theNextRoundNeverStartsWithThePlayerJustPassed() {
        var logs = List.of(log(30L, "PLAYER_PASSED", c, null), log(20L, "PLAYER_PASSED", b, null),
                log(10L, "PLAYER_PASSED", a, null));
        assertThat(AuctionPickPool.candidates(List.of(a, b, c), logs)).containsExactly(a, b);
    }

    @Test
    void theOnlyPlayerLeftCanBeDrawnAgain() {
        var logs = List.of(log(10L, "PLAYER_PASSED", a, null));
        assertThat(AuctionPickPool.candidates(List.of(a), logs)).containsExactly(a);
    }

    @Test
    void anUndonePassDoesNotCount() {
        var logs = List.of(log(20L, "PLAYER_UNDONE", a, "undoLogId=10; undoneAction=PLAYER_PASSED"),
                log(10L, "PLAYER_PASSED", a, null));
        assertThat(AuctionPickPool.candidates(List.of(a, b), logs)).containsExactly(a, b);
    }

    @Test
    void passesFromBeforeAResetDoNotCount() {
        var logs = List.of(log(20L, "AUCTION_RESET", null, null), log(10L, "PLAYER_PASSED", a, null));
        assertThat(AuctionPickPool.candidates(List.of(a, b), logs)).containsExactly(a, b);
    }

    private static SportsAuctionPlayer player(Long id) {
        return SportsAuctionPlayer.builder().id(id).playerName("P" + id).build();
    }

    private static SportsAuctionSessionLog log(Long id, String action, SportsAuctionPlayer player, String notes) {
        return SportsAuctionSessionLog.builder().id(id).action(action).player(player).notes(notes).build();
    }
}
