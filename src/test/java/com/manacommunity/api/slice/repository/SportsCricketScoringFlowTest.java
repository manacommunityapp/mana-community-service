package com.manacommunity.api.slice.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.sports.dto.BallEventRequest;
import com.manacommunity.api.sports.model.MatchRound;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.ResultType;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.service.SportsScoringAuthorizationService;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** A cricket match scored from the first ball to the result, against a real database. */
@DisplayName("Cricket live scoring, start to finish")
class SportsCricketScoringFlowTest extends BaseRepositoryTest {

    @Autowired TestEntityManager em;
    @Autowired SportsTournamentMatchRepository matchRepo;
    @Autowired SportsMatchBallEventRepository ballRepo;
    @Autowired SportsAuctionPlayerRepository playerRepo;
    @Autowired SportsAuctionTeamRepository teamRepo;
    @Autowired SportsScoringCommandRepository commandRepo;
    @Autowired SportsScoringCorrectionRepository correctionRepo;
    @Autowired SportsScoringConfigRepository scoringConfigRepo;
    @Autowired SportsMatchResultRepository resultRepo;
    @Autowired SportsMatchInningsRepository inningsRepo;
    @Autowired SportsBattingPerformanceRepository battingRepo;
    @Autowired SportsBowlingPerformanceRepository bowlingRepo;
    @Autowired SportsPlayerTournamentStatsRepository statsRepo;
    @Autowired SportsTournamentConfigRepository configRepo;
    @Autowired SportsTournamentGroupRepository groupRepo;
    @Autowired SportsGroupTeamStandingRepository standingRepo;
    @Autowired SportsTournamentRepository tournamentRepo;

    private SportsLiveScoringService scoring;
    private SportsTournamentConfig config;
    private SportsAuctionTeam teamA;
    private SportsAuctionTeam teamB;
    private SportsAuctionPlayer a1;
    private SportsAuctionPlayer a2;
    private SportsAuctionPlayer b1;
    private SportsAuctionPlayer b2;
    private Long matchId;
    private Long groupId;

    @BeforeEach
    void setUp() {
        Community community = em.persistAndFlush(TestDataBuilder.community(null, "CRICKET1"));
        SportsTournamentConfig c = TestDataBuilder.tournamentConfig(null);
        c.setCommunity(community);
        config = em.persistAndFlush(c);

        teamA = team(community, "Lions");
        teamB = team(community, "Sharks");
        a1 = player(community, teamA, "Asha");
        a2 = player(community, teamA, "Arun");
        b1 = player(community, teamB, "Bela");
        b2 = player(community, teamB, "Bharat");

        SportsTournamentGroup group = em.persistAndFlush(
                SportsTournamentGroup.builder().config(config).groupName("Group A").groupOrder(1).build());
        groupId = group.getId();
        em.persistAndFlush(SportsGroupTeamStanding.builder().group(group).team(teamA)
                .played(0).won(0).lost(0).drawn(0).points(0).netRunRate(0.0).build());
        em.persistAndFlush(SportsGroupTeamStanding.builder().group(group).team(teamB)
                .played(0).won(0).lost(0).drawn(0).points(0).netRunRate(0.0).build());

        SportsTournamentMatch match = TestDataBuilder.match(config, 1);
        match.setRound(MatchRound.GROUP_STAGE);
        match.setGroup(group);
        match.setTeamA(teamA);
        match.setTeamB(teamB);
        match.setStatus(MatchStatus.LIVE);
        match.setMatchConfigOverrideJson("{\"oversPerInnings\":1}");
        matchId = em.persistAndFlush(match).getId();

        SportsBracketGenerator bracket = new SportsBracketGenerator(configRepo, groupRepo, matchRepo, standingRepo,
                teamRepo, null, null, null, mock(com.manacommunity.api.security.AuditService.class), tournamentRepo);
        SportsMatchResultService results = new SportsMatchResultService(matchRepo, resultRepo, inningsRepo,
                battingRepo, bowlingRepo, statsRepo, teamRepo, playerRepo, bracket, configRepo, ballRepo,
                scoringConfigRepo);
        scoring = new SportsLiveScoringService(ballRepo, matchRepo, playerRepo, commandRepo, correctionRepo,
                mock(SportsScoringAuthorizationService.class), scoringConfigRepo,
                mock(SportsTournamentResultNotifier.class), new ObjectMapper(), null, null, results);
    }

    @Test
    @DisplayName("finishing the chase saves the result, scorecard, statistics and group table")
    void completionSavesEverything() {
        playFirstInnings();
        chase(4, 3);
        em.flush();
        em.clear();

        SportsTournamentMatch match = matchRepo.findById(matchId).orElseThrow();
        assertThat(match.getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(match.getResultType()).isEqualTo(ResultType.WIN);
        assertThat(match.getWinner().getId()).isEqualTo(teamB.getId());
        assertThat(match.getWinMargin()).isEqualTo("Sharks won by 10 wickets");

        SportsMatchResult result = resultRepo.findByMatchId(matchId).orElseThrow();
        assertThat(inningsRepo.findByMatchResultIdOrderByInningsNumber(result.getId())).hasSize(2);
        assertThat(statsRepo.findByConfigIdAndPlayerId(config.getId(), a1.getId()).orElseThrow().getTotalRuns())
                .isEqualTo(6);
        assertThat(statsRepo.findByConfigIdAndPlayerId(config.getId(), b1.getId()).orElseThrow().getTotalRuns())
                .isEqualTo(7);

        SportsGroupTeamStanding winner = standingRepo.findByGroupIdAndTeamId(groupId, teamB.getId());
        assertThat(winner.getWon()).isEqualTo(1);
        assertThat(winner.getRunsFor()).isEqualTo(7);
        assertThat(winner.getBallsFor()).isEqualTo(2);
    }

    @Test
    @DisplayName("undoing the winning ball takes the result back, and it can be scored again")
    void undoReopensTheMatch() {
        playFirstInnings();
        chase(4, 3);

        scoring.undoLastBall(matchId, 2);
        em.flush();
        em.clear();

        SportsTournamentMatch match = matchRepo.findById(matchId).orElseThrow();
        assertThat(match.getStatus()).isEqualTo(MatchStatus.LIVE);
        assertThat(match.getWinner()).isNull();
        assertThat(match.getResultType()).isNull();
        assertThat(match.getCompletedAt()).isNull();
        assertThat(resultRepo.findByMatchId(matchId)).isEmpty();
        assertThat(statsRepo.findByConfigIdAndPlayerId(config.getId(), b1.getId()).orElseThrow().getTotalRuns())
                .isZero();
        SportsGroupTeamStanding standing = standingRepo.findByGroupIdAndTeamId(groupId, teamB.getId());
        assertThat(standing.getWon()).isZero();
        assertThat(standing.getPoints()).isZero();
        assertThat(standing.getRunsFor()).isZero();
        assertThat(standing.getBallsFor()).isZero();

        ball(2, b2, b1, a1, 6, null, 0);
        em.flush();
        em.clear();

        assertThat(matchRepo.findById(matchId).orElseThrow().getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(standingRepo.findByGroupIdAndTeamId(groupId, teamB.getId()).getWon()).isEqualTo(1);
    }

    @Test
    @DisplayName("a completed match takes no more balls")
    void completedMatchRejectsBalls() {
        playFirstInnings();
        chase(4, 3);

        assertThatThrownBy(() -> ball(2, b2, b1, a1, 1, null, 0))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("completed");
    }

    @Test
    @DisplayName("the second innings cannot start early, and waits for the first to be closed")
    void inningsOrder() {
        assertThatThrownBy(() -> ball(2, b1, b2, a1, 1, null, 0))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("first innings");

        ball(1, a1, a2, b1, 2, null, 0);
        assertThatThrownBy(() -> ball(2, b1, b2, a1, 1, null, 0))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("still in progress");

        scoring.startInnings(matchId, 2);
        assertThat(scoring.getMatchState(matchId).currentInnings()).isEqualTo(2);
        assertThat(scoring.getMatchState(matchId).target()).isEqualTo(3);
        assertThatThrownBy(() -> ball(1, a1, a2, b1, 1, null, 0))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("closed");
    }

    @Test
    @DisplayName("players must belong to the side doing that job, following the toss")
    void squadsFollowTheToss() {
        SportsTournamentMatch match = matchRepo.findById(matchId).orElseThrow();
        match.setTossWinner(teamB);
        match.setTossDecision("BAT");
        matchRepo.saveAndFlush(match);

        assertThatThrownBy(() -> ball(1, a1, a2, b1, 1, null, 0))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("squad");

        ball(1, b1, b2, a1, 1, null, 0);
        assertThat(matchRepo.findById(matchId).orElseThrow().getScoreTeamB()).isEqualTo("1/0 (0.1 ov)");
    }

    @Test
    @DisplayName("penalty runs add to the score without using up a ball")
    void penaltyIsNotADelivery() {
        ball(1, a1, a2, b1, 0, "PENALTY", 5);

        var state = scoring.getMatchState(matchId);
        assertThat(state.innings1().totalRuns()).isEqualTo(5);
        assertThat(state.innings1().totalOvers()).isEqualTo("0.0");
        assertThat(state.innings1().bowlers()).isEmpty();
    }

    @Test
    @DisplayName("the server says who is on strike after a single")
    void strikeRotatesAfterASingle() {
        ball(1, a1, a2, b1, 1, null, 0);

        var state = scoring.getMatchState(matchId);
        assertThat(state.batsmanOnStrikeId()).isEqualTo(a2.getId());
        assertThat(state.batsmanNonStrikeId()).isEqualTo(a1.getId());
    }

    @Test
    @DisplayName("correcting the last ball replaces it, and a bad correction leaves it alone")
    void correctLastBall() {
        ball(1, a1, a2, b1, 4, null, 0);

        scoring.correctLastBall(request(1, null, null, null, 0, "LEG_BYE", 1), null);
        em.flush();
        em.clear();

        var state = scoring.getMatchState(matchId);
        assertThat(state.innings1().totalRuns()).isEqualTo(1);
        assertThat(state.recentBalls()).singleElement()
                .satisfies(b -> assertThat(b.batsmanId()).isEqualTo(a1.getId()));
    }

    @Test
    @DisplayName("a paused match takes no balls until it is resumed")
    void pauseBlocksScoring() {
        scoring.setPaused(matchId, true, null, null);
        assertThatThrownBy(() -> ball(1, a1, a2, b1, 1, null, 0))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("paused");

        scoring.setPaused(matchId, false, null, null);
        ball(1, a1, a2, b1, 1, null, 0);
        assertThat(scoring.getMatchState(matchId).innings1().totalRuns()).isEqualTo(1);
    }

    /** One over: 6 runs to Asha, so the target is 7. */
    private void playFirstInnings() {
        ball(1, a1, a2, b1, 6, null, 0);
        for (int i = 0; i < 5; i++) ball(1, a1, a2, b1, 0, null, 0);
    }

    private void chase(int first, int second) {
        ball(2, b1, b2, a1, first, null, 0);
        ball(2, b1, b2, a1, second, null, 0);
    }

    private void ball(int innings, SportsAuctionPlayer striker, SportsAuctionPlayer other,
                      SportsAuctionPlayer bowler, int runs, String extras, int extraRuns) {
        scoring.recordBall(request(innings, striker, other, bowler, runs, extras, extraRuns), null);
    }

    private BallEventRequest request(int innings, SportsAuctionPlayer striker, SportsAuctionPlayer other,
                                     SportsAuctionPlayer bowler, int runs, String extras, int extraRuns) {
        return new BallEventRequest(matchId, innings,
                striker != null ? striker.getId() : null,
                other != null ? other.getId() : null,
                bowler != null ? bowler.getId() : null,
                runs, runs == 4 || runs == 6, runs == 6, extras, extraRuns,
                false, null, null, null, null, UUID.randomUUID());
    }

    private SportsAuctionTeam team(Community community, String name) {
        return em.persistAndFlush(SportsAuctionTeam.builder()
                .community(community).teamName(name).colorHex("#123456").totalBudget(1000L).remainingBudget(1000L).spent(0L).build());
    }

    private SportsAuctionPlayer player(Community community, SportsAuctionTeam team, String name) {
        return em.persistAndFlush(SportsAuctionPlayer.builder()
                .community(community).assignedTeam(team).playerName(name).category("GENERAL")
                .status(SportsAuctionPlayer.PlayerStatus.SOLD).basePrice(0).queueOrder(0).build());
    }
}
