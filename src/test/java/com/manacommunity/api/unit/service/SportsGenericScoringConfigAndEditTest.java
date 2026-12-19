package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.sports.dto.SportsMatchResultRequest;
import com.manacommunity.api.sports.dto.SportsScoringConfigRequest;
import com.manacommunity.api.sports.dto.SportsScoringConfigResponse;
import com.manacommunity.api.sports.engine.BadmintonScoringEngine;
import com.manacommunity.api.sports.engine.DefaultScoringEngine;
import com.manacommunity.api.sports.engine.ScoringEngineRegistry;
import com.manacommunity.api.sports.engine.TennisScoringEngine;
import com.manacommunity.api.sports.model.MatchRound;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.ResultType;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.service.SportsMatchEventOutboxRelay;
import com.manacommunity.api.sports.service.SportsScoringAuthorizationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Scoring Config, Set Normalization & Post-Result Re-Edit")
class SportsGenericScoringConfigAndEditTest {

    @Mock private SportsMatchEventRepository eventRepo;
    @Mock private SportsMatchPeriodScoreRepository periodScoreRepo;
    @Mock private SportsPlayerMatchStatsRepository playerStatsRepo;
    @Mock private SportsScoringConfigRepository scoringConfigRepo;
    @Mock private SportsTournamentMatchRepository matchRepo;
    @Mock private SportsAuctionTeamRepository teamRepo;
    @Mock private SportsAuctionPlayerRepository playerRepo;
    @Mock private SportsScoringCommandRepository commandRepo;
    @Mock private SportsScoringCorrectionRepository correctionRepo;
    @Mock private SportsScoringAuthorizationService authService;
    @Mock private SportsBracketGenerator bracketGenerator;
    @Mock private SportsTournamentResultNotifier resultNotifier;
    @Mock private SportsMatchEventOutboxRelay outboxRelay;
    @Mock private SportsTournamentConfigRepository configRepo;
    @Mock private SportsTournamentGroupRepository groupRepo;
    @Mock private SportsGroupTeamStandingRepository standingRepo;
    @Mock private SportsSeedingService seedingService;
    @Mock private SportsTimeSlotAllocator timeSlotAllocator;
    @Mock private SportsCourtAllocator courtAllocator;
    @Mock private AuditService auditService;
    @Mock private SportsTournamentRepository tournamentRepo;

    private SportsGenericScoringService buildScoringService() {
        ScoringEngineRegistry registry = new ScoringEngineRegistry(
                List.of(new BadmintonScoringEngine(), new TennisScoringEngine(), new DefaultScoringEngine()),
                new DefaultScoringEngine()
        );
        return new SportsGenericScoringService(
                eventRepo, periodScoreRepo, playerStatsRepo, scoringConfigRepo, matchRepo,
                teamRepo, playerRepo, commandRepo, correctionRepo, authService,
                registry, bracketGenerator, resultNotifier, new ObjectMapper(), null, outboxRelay
        );
    }

    @Test
    @DisplayName("Normalizes Table Tennis with space to TABLE_TENNIS default config (5 sets x 11 pts)")
    void tableTennisSpaceNormalizedDefaultConfig() {
        SportsGenericScoringService svc = buildScoringService();

        SportsScoringConfigResponse resp = svc.getDefaultScoringConfig("Table Tennis");

        assertThat(resp.sportType()).isEqualTo("TABLE_TENNIS");
        assertThat(resp.periodsCount()).isEqualTo(5);
        assertThat(resp.pointsToWinPeriod()).isEqualTo(11);
        assertThat(resp.mustWinByTwo()).isTrue();
        assertThat(resp.periodsToWin()).isEqualTo(3);
    }

    @Test
    @DisplayName("saveScoringConfig with clearMatchOverrides=true clears per-match overrides so event changes apply")
    void saveScoringConfigClearsMatchOverridesWhenRequested() {
        SportsGenericScoringService svc = buildScoringService();
        SportsTournamentMatch m1 = SportsTournamentMatch.builder()
                .id(101L)
                .status(MatchStatus.SCHEDULED)
                .matchConfigOverrideJson("{\"periodsCount\":1}")
                .build();

        when(scoringConfigRepo.findByConfigId(55L)).thenReturn(Optional.empty());
        when(scoringConfigRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.findByConfigId(55L)).thenReturn(List.of(m1));

        SportsScoringConfigResponse saved = svc.saveScoringConfig(new SportsScoringConfigRequest(
                55L, "Table Tennis", 3, 15, true, 2,
                null, false, false, null, null, null, null, null, null, null
        ), true);

        assertThat(saved.sportType()).isEqualTo("TABLE_TENNIS");
        assertThat(saved.periodsCount()).isEqualTo(3);
        assertThat(m1.getMatchConfigOverrideJson()).isNull();
        verify(matchRepo).saveAll(List.of(m1));
    }

    @Test
    @DisplayName("replacePeriodScores removes stale Set 3 when completed 3-set match is edited to 2 sets")
    void replacePeriodScoresRemovesStaleSets() {
        SportsGenericScoringService svc = buildScoringService();
        SportsTournamentConfig cfg = SportsTournamentConfig.builder().id(10L).build();
        SportsScoringConfig scoringCfg = SportsScoringConfig.builder().id(1L).config(cfg).sportType("TABLE_TENNIS").build();
        SportsAuctionTeam tA = SportsAuctionTeam.builder().id(1L).teamName("Alice").build();
        SportsAuctionTeam tB = SportsAuctionTeam.builder().id(2L).teamName("Bob").build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(200L).config(cfg).teamA(tA).teamB(tB).status(MatchStatus.COMPLETED).build();

        SportsMatchPeriodScore s1 = SportsMatchPeriodScore.builder().id(1L).match(match).periodNumber(1).periodLabel("Set 1").scoreTeamA(11).scoreTeamB(9).build();
        SportsMatchPeriodScore s2 = SportsMatchPeriodScore.builder().id(2L).match(match).periodNumber(2).periodLabel("Set 2").scoreTeamA(9).scoreTeamB(11).build();
        SportsMatchPeriodScore s3 = SportsMatchPeriodScore.builder().id(3L).match(match).periodNumber(3).periodLabel("Set 3").scoreTeamA(11).scoreTeamB(8).build();

        when(matchRepo.findById(200L)).thenReturn(Optional.of(match));
        when(scoringConfigRepo.findByConfigId(10L)).thenReturn(Optional.of(scoringCfg));
        when(periodScoreRepo.findByMatchIdOrderByPeriodNumber(200L))
                .thenReturn(List.of(s1, s2, s3), List.of(s1, s2));
        when(periodScoreRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = svc.replacePeriodScores(200L, List.of(
                Map.of("periodNumber", 1, "scoreA", 11, "scoreB", 6),
                Map.of("periodNumber", 2, "scoreA", 11, "scoreB", 7)
        ));

        assertThat(result).hasSize(2);
        verify(periodScoreRepo).deleteAll(List.of(s3));
        assertThat(match.getScoreTeamA()).isEqualTo("11, 11");
        assertThat(match.getScoreTeamB()).isEqualTo("6, 7");
    }

    @Test
    @DisplayName("Editing COMPLETED group match reverts previous standing instead of double counting & updates scheduled next round")
    void editCompletedGroupAndBracketMatchSafely() {
        SportsBracketGenerator gen = new SportsBracketGenerator(
                configRepo, groupRepo, matchRepo, standingRepo, teamRepo,
                seedingService, timeSlotAllocator, courtAllocator, auditService, tournamentRepo
        );

        SportsTournamentConfig cfg = SportsTournamentConfig.builder()
                .id(1L).pointsForWin(2).pointsForLoss(0).pointsForDraw(1).build();
        SportsTournamentGroup grp = SportsTournamentGroup.builder().id(5L).config(cfg).groupName("Group A").build();
        SportsAuctionTeam tA = SportsAuctionTeam.builder().id(11L).teamName("Alpha").build();
        SportsAuctionTeam tB = SportsAuctionTeam.builder().id(12L).teamName("Bravo").build();

        // Previously Alpha beat Bravo in group match
        SportsTournamentMatch nextSf = SportsTournamentMatch.builder()
                .id(500L).config(cfg).round(MatchRound.SEMI_FINAL).matchNumber(1)
                .status(MatchStatus.SCHEDULED).winnerFeedFromMatchA(99L).teamA(tA).placeholderTeamA("Alpha").build();
        SportsTournamentMatch grpMatch = SportsTournamentMatch.builder()
                .id(99L).config(cfg).group(grp).teamA(tA).teamB(tB)
                .status(MatchStatus.COMPLETED).winner(tA).winnerSide("A").resultType(ResultType.WIN)
                .winnerAdvancesToMatchId(500L).build();
        SportsGroupTeamStanding stA = SportsGroupTeamStanding.builder().group(grp).team(tA).played(1).won(1).lost(0).drawn(0).points(2).build();
        SportsGroupTeamStanding stB = SportsGroupTeamStanding.builder().group(grp).team(tB).played(1).won(0).lost(1).drawn(0).points(0).build();

        when(matchRepo.findById(99L)).thenReturn(Optional.of(grpMatch));
        when(matchRepo.findById(500L)).thenReturn(Optional.of(nextSf));
        when(teamRepo.findById(12L)).thenReturn(Optional.of(tB));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(standingRepo.findByGroupIdAndTeamId(5L, 11L)).thenReturn(stA);
        when(standingRepo.findByGroupIdAndTeamId(5L, 12L)).thenReturn(stB);

        // Edit result so Bravo won instead
        gen.applyResult(new SportsMatchResultRequest(
                99L, 12L, "1", "3", "Corrected score",
                null, null, null, null, "Bravo", "B", null, null, null, null
        ));

        assertThat(stA.getPlayed()).isEqualTo(1);
        assertThat(stA.getWon()).isEqualTo(0);
        assertThat(stA.getLost()).isEqualTo(1);
        assertThat(stA.getPoints()).isEqualTo(0);

        assertThat(stB.getPlayed()).isEqualTo(1);
        assertThat(stB.getWon()).isEqualTo(1);
        assertThat(stB.getLost()).isEqualTo(0);
        assertThat(stB.getPoints()).isEqualTo(2);

        assertThat(nextSf.getTeamA()).isEqualTo(tB);
        assertThat(nextSf.getPlaceholderTeamA()).isEqualTo("Bravo");
    }

    @Test
    @DisplayName("Blocks changing winner of COMPLETED match if next-round match is already COMPLETED")
    void blocksWinnerChangeWhenNextRoundAlreadyCompleted() {
        SportsBracketGenerator gen = new SportsBracketGenerator(
                configRepo, groupRepo, matchRepo, standingRepo, teamRepo,
                seedingService, timeSlotAllocator, courtAllocator, auditService, tournamentRepo
        );

        SportsTournamentConfig cfg = SportsTournamentConfig.builder().id(1L).build();
        SportsAuctionTeam tA = SportsAuctionTeam.builder().id(11L).teamName("Alpha").build();
        SportsAuctionTeam tB = SportsAuctionTeam.builder().id(12L).teamName("Bravo").build();
        SportsTournamentMatch completedFinal = SportsTournamentMatch.builder()
                .id(600L).config(cfg).round(MatchRound.FINAL).matchNumber(1)
                .status(MatchStatus.COMPLETED).winnerFeedFromMatchA(100L).teamA(tA).placeholderTeamA("Alpha").build();
        SportsTournamentMatch sfMatch = SportsTournamentMatch.builder()
                .id(100L).config(cfg).round(MatchRound.SEMI_FINAL).teamA(tA).teamB(tB)
                .status(MatchStatus.COMPLETED).winner(tA).winnerSide("A").resultType(ResultType.WIN)
                .winnerAdvancesToMatchId(600L).build();

        when(matchRepo.findById(100L)).thenReturn(Optional.of(sfMatch));
        when(matchRepo.findById(600L)).thenReturn(Optional.of(completedFinal));
        when(teamRepo.findById(12L)).thenReturn(Optional.of(tB));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> gen.applyResult(new SportsMatchResultRequest(
                100L, 12L, "1", "3", "Attempt flip",
                null, null, null, null, "Bravo", "B", null, null, null, null
        )))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("already COMPLETED");
    }

    @Test
    @DisplayName("Normalizes Cricket (Tennis Ball) to CRICKET_TENNIS_BALL and resolves default config without engine error")
    void cricketTennisBallNormalizedDefaultConfig() {
        SportsGenericScoringService svc = buildScoringService();

        SportsScoringConfigResponse resp = svc.getDefaultScoringConfig("Cricket (Tennis Ball)");

        assertThat(resp.sportType()).isEqualTo("CRICKET_TENNIS_BALL");
        assertThat(resp.oversPerInnings()).isEqualTo(20);
        assertThat(resp.maxOversPerBowler()).isEqualTo(4);
        assertThat(resp.ballsPerOver()).isEqualTo(6);

        SportsMeta tennisBallCricket = SportsMeta.builder().id(10L).name("Cricket (Tennis Ball)").build();
        SportsTournamentConfig cfg = SportsTournamentConfig.builder().id(57L).sport(tennisBallCricket).build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(493L).config(cfg).matchConfigOverrideJson("{\"oversPerInnings\":8,\"ballsPerOver\":6}")
                .build();
        when(matchRepo.findById(493L)).thenReturn(Optional.of(match));
        when(scoringConfigRepo.findByConfigId(57L)).thenReturn(Optional.empty());

        SportsScoringConfigResponse effective = svc.getEffectiveMatchConfig(493L);
        assertThat(effective.sportType()).isEqualTo("CRICKET_TENNIS_BALL");
        assertThat(effective.oversPerInnings()).isEqualTo(8);
    }
}
