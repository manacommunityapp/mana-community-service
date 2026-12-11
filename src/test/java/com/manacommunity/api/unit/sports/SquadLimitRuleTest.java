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
        assertThat(SquadLimitRule.message(5, 1)).contains("5 players").contains("1 team is still below 5");
        assertThat(SquadLimitRule.message(5, 3)).contains("3 teams are still below 5");
    }
}
