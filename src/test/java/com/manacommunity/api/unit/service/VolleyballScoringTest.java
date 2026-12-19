package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.sports.dto.SportsGenericScoreRequest;
import com.manacommunity.api.sports.dto.SportsMatchResultRequest;
import com.manacommunity.api.sports.dto.SportsScoringConfigResponse;
import com.manacommunity.api.sports.engine.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.service.SportsMatchEventOutboxRelay;
import com.manacommunity.api.sports.service.SportsScoringAuthorizationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Volleyball scoring, point by point")
class VolleyballScoringTest {

    /** A match scored through the real service over in-memory repositories. */
    private static class Game {
        final List<SportsMatchEvent> events = new ArrayList<>();
        final List<SportsMatchPeriodScore> periods = new ArrayList<>();
        final SportsBracketGenerator bracket = mock(SportsBracketGenerator.class);
        final SportsTournamentResultNotifier notifier = mock(SportsTournamentResultNotifier.class);
        final SportsTournamentMatch match;
        final SportsGenericScoringService svc;

        Game(String sport) {
            SportsMeta meta = new SportsMeta();
            meta.setName(sport);
            SportsTournamentConfig cfg = SportsTournamentConfig.builder().id(10L).sport(meta).build();
            SportsAuctionTeam a = SportsAuctionTeam.builder().id(1L).teamName("Falcons").build();
            SportsAuctionTeam b = SportsAuctionTeam.builder().id(2L).teamName("Otters").build();
            match = SportsTournamentMatch.builder()
                    .id(200L).config(cfg).teamA(a).teamB(b).status(MatchStatus.SCHEDULED).build();

            SportsMatchEventRepository eventRepo = mock(SportsMatchEventRepository.class);
            when(eventRepo.save(any())).thenAnswer(i -> {
                SportsMatchEvent e = i.getArgument(0);
                if (e.getId() == null) {
                    e.setId((long) events.size() + 1);
                    events.add(e);
                }
                return e;
            });
            when(eventRepo.findByMatchIdAndIsUndoneFalseOrderByCreatedAt(200L))
                    .thenAnswer(i -> events.stream().filter(e -> !e.getIsUndone()).toList());
            when(eventRepo.findByMatchIdAndPeriodNumberAndIsUndoneFalse(any(), any()))
                    .thenAnswer(i -> events.stream()
                            .filter(e -> !e.getIsUndone() && e.getPeriodNumber().equals(i.getArgument(1)))
                            .toList());

            SportsMatchPeriodScoreRepository periodRepo = mock(SportsMatchPeriodScoreRepository.class);
            when(periodRepo.save(any())).thenAnswer(i -> {
                SportsMatchPeriodScore p = i.getArgument(0);
                if (!periods.contains(p)) periods.add(p);
                return p;
            });
            when(periodRepo.findByMatchIdOrderByPeriodNumber(200L)).thenAnswer(i -> periods.stream()
                    .sorted(Comparator.comparing(SportsMatchPeriodScore::getPeriodNumber)).toList());

            SportsTournamentMatchRepository matchRepo = mock(SportsTournamentMatchRepository.class);
            when(matchRepo.findById(200L)).thenReturn(Optional.of(match));
            when(matchRepo.save(any())).thenAnswer(i -> i.getArgument(0));

            SportsAuctionTeamRepository teamRepo = mock(SportsAuctionTeamRepository.class);
            when(teamRepo.findById(1L)).thenReturn(Optional.of(a));
            when(teamRepo.findById(2L)).thenReturn(Optional.of(b));

            SportsScoringConfigRepository configRepo = mock(SportsScoringConfigRepository.class);
            when(configRepo.findByConfigId(10L)).thenReturn(Optional.empty());

            ScoringEngineRegistry registry = new ScoringEngineRegistry(
                    List.of(new BadmintonScoringEngine(), new TennisScoringEngine(),
                            new VolleyballScoringEngine(), new DefaultScoringEngine()),
                    new DefaultScoringEngine());

            svc = new SportsGenericScoringService(eventRepo, periodRepo,
                    mock(SportsPlayerMatchStatsRepository.class), configRepo, matchRepo, teamRepo,
                    mock(SportsAuctionPlayerRepository.class), mock(SportsScoringCommandRepository.class),
                    mock(SportsScoringCorrectionRepository.class), mock(SportsScoringAuthorizationService.class),
                    registry, bracket, notifier, new ObjectMapper(), null, mock(SportsMatchEventOutboxRelay.class));
        }

        void point(long team, int set) {
            svc.recordEvent(new SportsGenericScoreRequest(200L, team, null, "POINT", set, null, 1, null, null), null);
        }

        /** Scores a set to a:b with the leader's points last, without ending it. */
        void play(int set, int a, int b) {
            for (int i = 0; i < Math.min(a, b); i++) {
                point(1, set);
                point(2, set);
            }
            for (int i = 0; i < Math.abs(a - b); i++) point(a > b ? 1 : 2, set);
        }

        /** Plays a set and ends it, as the scorer's button does, unless the match is over. */
        void set(int number, int a, int b) {
            play(number, a, b);
            if (match.getStatus() != MatchStatus.COMPLETED) svc.completePeriod(200L, number);
        }

        String setsWon() {
            var state = svc.getMatchState(200L);
            return state.periodsWonA() + "-" + state.periodsWonB();
        }
    }

    @Test
    void anOrdinarySetIsPlayedTo25AndWonByTwo() {
        Game game = new Game("Volleyball");

        game.play(1, 15, 10);
        assertThat(game.setsWon()).isEqualTo("0-0");

        Game deuce = new Game("Volleyball");
        deuce.play(1, 25, 24);
        assertThat(deuce.setsWon()).isEqualTo("0-0");
        deuce.point(1, 1);
        assertThat(deuce.setsWon()).isEqualTo("1-0");

        Game past25 = new Game("Volleyball");
        past25.play(1, 31, 29);
        assertThat(past25.setsWon()).isEqualTo("1-0");
    }

    @Test
    void theFifthSetIsPlayedTo15AndFinishesTheMatch() {
        Game game = new Game("Volleyball");
        game.set(1, 25, 20);
        game.set(2, 20, 25);
        game.set(3, 25, 20);
        game.set(4, 20, 25);

        game.play(5, 14, 10);
        assertThat(game.match.getStatus()).isEqualTo(MatchStatus.LIVE);
        game.point(1, 5);

        assertThat(game.match.getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(game.match.getWinnerName()).isEqualTo("Falcons");
        assertThat(game.setsWon()).isEqualTo("3-2");
    }

    @Test
    void theWinningPointAdvancesTheBracketAndSendsTheResultOnce() {
        Game game = new Game("Volleyball");
        // The bracket takes an already-completed match for a correction and takes the old result
        // off the group standings first, so it has to be told before the match is marked completed.
        List<MatchStatus> statusWhenBracketWasTold = new ArrayList<>();
        when(game.bracket.applyResult(any())).thenAnswer(i -> {
            statusWhenBracketWasTold.add(game.match.getStatus());
            return null;
        });
        game.set(1, 25, 20);
        game.set(2, 26, 24);
        game.play(3, 25, 18);
        game.svc.completePeriod(200L, 3); // a scorer's screen that asks again changes nothing

        ArgumentCaptor<SportsMatchResultRequest> result = ArgumentCaptor.forClass(SportsMatchResultRequest.class);
        verify(game.bracket).applyResult(result.capture());
        assertThat(result.getValue().winnerTeamId()).isEqualTo(1L);
        assertThat(result.getValue().scoreTeamA()).isEqualTo("25, 26, 25");
        assertThat(statusWhenBracketWasTold).containsExactly(MatchStatus.LIVE);
        verify(game.notifier).notifyMatchResult(200L);
        assertThat(game.match.getWinnerSide()).isEqualTo("A");
    }

    @Test
    void aFinishedMatchTakesNoMorePoints() {
        Game game = new Game("Volleyball");
        game.set(1, 25, 20);
        game.set(2, 25, 20);
        game.play(3, 25, 20);

        assertThatThrownBy(() -> game.point(2, 3))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("already completed");
        assertThat(game.match.getStatus()).isEqualTo(MatchStatus.COMPLETED);
    }

    @Test
    void undoingTheWinningPointReopensTheMatch() {
        Game game = new Game("Volleyball");
        game.set(1, 25, 20);
        game.set(2, 25, 20);
        game.play(3, 25, 20);

        game.svc.undoLastEvent(200L);

        verify(game.bracket).revertResult(game.match);
    }

    @Test
    void beachVolleyballIsTwoSetsTo21OfThreeWithA15PointDecider() {
        Game game = new Game("Beach Volleyball");
        SportsScoringConfigResponse rules = game.svc.getEffectiveMatchConfig(200L);
        assertThat(rules.periodsCount()).isEqualTo(3);
        assertThat(rules.periodsToWin()).isEqualTo(2);
        assertThat(rules.pointsToWinPeriod()).isEqualTo(21);

        game.set(1, 21, 17);
        game.set(2, 18, 21);
        game.play(3, 15, 13);

        assertThat(game.match.getStatus()).isEqualTo(MatchStatus.COMPLETED);
    }

    @Test
    void anOldCapValueDoesNotLengthenTheDecidingSet() {
        SportsScoringConfig rules = SportsScoringConfig.builder()
                .sportType("VOLLEYBALL").periodsCount(5).periodsToWin(3)
                .pointsToWinPeriod(25).mustWinByTwo(true).tiebreakPointsToWin(30).build();
        SportsMatchPeriodScore fifth = SportsMatchPeriodScore.builder()
                .periodNumber(5).scoreTeamA(25).scoreTeamB(20).build();

        assertThat(new VolleyballScoringEngine().checkPeriodWon(null, fifth, rules)).isTrue();
    }

    @Test
    void getMatchStateIncludesRecordedTossWinnerAndDecision() {
        Game game = new Game("Volleyball");
        game.match.setTossWinner(game.match.getTeamA());
        game.match.setTossDecision("SERVE");
        game.match.setVersion(24L);

        var state = game.svc.getMatchState(200L);

        assertThat(state.tossWinnerTeamId()).isEqualTo(1L);
        assertThat(state.tossDecision()).isEqualTo("SERVE");
        assertThat(state.matchVersion()).isEqualTo(24L);
    }
}
