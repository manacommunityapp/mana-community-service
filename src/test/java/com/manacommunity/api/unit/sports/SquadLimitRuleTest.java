package com.manacommunity.api.unit.sports;

import com.manacommunity.api.sports.util.SquadLimitRule;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SquadLimitRuleTest {

    @Test
    void noLimitMeansNobodyWaits() {
        assertThat(SquadLimitRule.mustWait(null, 9, List.of(0L, 0L))).isFalse();
        assertThat(SquadLimitRule.mustWait(0, 9, List.of(0L, 0L))).isFalse();
    }

    @Test
    void aTeamBelowTheLimitCanAlwaysBid() {
        assertThat(SquadLimitRule.mustWait(5, 4, List.of(0L, 5L, 2L))).isFalse();
        assertThat(SquadLimitRule.mustWait(5, 0, List.of(5L, 5L))).isFalse();
    }

    @Test
    void aTeamAtTheLimitWaitsWhileAnyOtherTeamIsBelow() {
        assertThat(SquadLimitRule.mustWait(5, 5, List.of(5L, 4L, 5L))).isTrue();
        assertThat(SquadLimitRule.mustWait(5, 6, List.of(5L, 0L))).isTrue();
    }

    @Test
    void onceEveryTeamReachesTheLimitExtraPlayersCanBeBoughtByAnyone() {
        assertThat(SquadLimitRule.mustWait(5, 5, List.of(5L, 5L, 5L))).isFalse();
        assertThat(SquadLimitRule.mustWait(5, 6, List.of(5L, 7L))).isFalse();
    }

    @Test
    void countsHowManyOtherTeamsAreStillBelow() {
        assertThat(SquadLimitRule.teamsStillBelow(5, List.of(5L, 4L, 0L, 9L))).isEqualTo(2);
    }

    @Test
    void messageNamesTheLimitAndTheTeamsStillBelow() {
        assertThat(SquadLimitRule.message(5, List.of("Rising Stars (4)")))
                .contains("5 players").contains("Still below 5: Rising Stars (4).");
        assertThat(SquadLimitRule.message(5, List.of("Rising Stars (4)", "Spikers (0)")))
                .contains("Still below 5: Rising Stars (4), Spikers (0).");
    }

    @Test
    void purseReserveProtectsRemainingMandatorySlotsUntilLastSlot() {
        assertThat(SquadLimitRule.maxSquadSize(4, 21)).isEqualTo(6L);
        assertThat(SquadLimitRule.mandatoryReserveForRemainingSlots(5, 0, 1000)).isEqualTo(4000L);
        assertThat(SquadLimitRule.mandatoryReserveForRemainingSlots(5, 4, 1000)).isEqualTo(0L);
        assertThat(SquadLimitRule.maxBidAllowed(10_000L, 5, 0, 6L, 1000)).isEqualTo(6_000L);
        assertThat(SquadLimitRule.maxBidAllowed(2_000L, 5, 4, 6L, 1000)).isEqualTo(2_000L);
        assertThat(SquadLimitRule.maxBidAllowed(2_000L, 5, 6, 6L, 1000)).isEqualTo(0L);
    }
}
