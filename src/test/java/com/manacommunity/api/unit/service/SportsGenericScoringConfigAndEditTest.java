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
import com.manacommunity.api.sports.model.TournamentType;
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

    @Test
    @DisplayName("Allows advancing winner into LIVE next-round match when target slot is still a placeholder")
    void allowsAdvancingWinnerIntoLiveNextMatchWhenSlotIsStillPlaceholder() {
        SportsBracketGenerator gen = new SportsBracketGenerator(
                configRepo, groupRepo, matchRepo, standingRepo, teamRepo,
                seedingService, timeSlotAllocator, courtAllocator, auditService, tournamentRepo
        );

        SportsTournamentConfig cfg = SportsTournamentConfig.builder()
                .id(58L)
                .tournamentType(TournamentType.KNOCKOUT_SINGLE)
                .build();

        SportsAuctionTeam teamA = SportsAuctionTeam.builder().id(937L).teamName("Player A").build();
        SportsAuctionTeam teamB = SportsAuctionTeam.builder().id(938L).teamName("Satyanarayana Y").build();
        SportsAuctionTeam qf3Placeholder = SportsAuctionTeam.builder().id(961L).teamName("Quarter Final 3 (Winner)").build();
        SportsAuctionTeam qf4Placeholder = SportsAuctionTeam.builder().id(962L).teamName("Quarter Final 4 (Winner)").build();

        SportsTournamentMatch nextSfMatch = SportsTournamentMatch.builder()
                .id(1203L)
                .config(cfg)
                .round(MatchRound.SEMI_FINAL)
                .matchNumber(14)
                .status(MatchStatus.LIVE)
                .teamA(qf3Placeholder)
                .teamB(qf4Placeholder)
                .winnerFeedFromMatchA(1200L)
                .placeholderTeamA("Quarter Final 3 (Winner)")
                .build();

        SportsTournamentMatch qfMatch = SportsTournamentMatch.builder()
                .id(1200L)
                .config(cfg)
                .round(MatchRound.QUARTER_FINAL)
                .matchNumber(11)
                .status(MatchStatus.SCHEDULED)
                .teamA(teamA)
                .teamB(teamB)
                .winnerAdvancesToMatchId(1203L)
                .build();

        when(matchRepo.findById(1200L)).thenReturn(Optional.of(qfMatch));
        when(matchRepo.findById(1203L)).thenReturn(Optional.of(nextSfMatch));
        when(teamRepo.findById(938L)).thenReturn(Optional.of(teamB));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(matchRepo.findByConfigId(58L)).thenReturn(List.of(qfMatch, nextSfMatch));

        SportsTournamentConfig result = gen.applyResult(new SportsMatchResultRequest(
                1200L, 938L, "0", "0", "Manual score override: WALK_OVER (Satyanarayana Y)",
                null, null, null, null, "Satyanarayana Y", "B", null, null, null, null
        ));

        assertThat(result).isSameAs(cfg);
        assertThat(qfMatch.getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(qfMatch.getWinner()).isEqualTo(teamB);
        assertThat(nextSfMatch.getTeamA()).isEqualTo(teamB);
        assertThat(nextSfMatch.getPlaceholderTeamA()).isEqualTo("Satyanarayana Y");
    }

    @Test
    @DisplayName("undoLastEvent steps back cleanly from empty 0-0 trailing set into Set 1")
    void undoLastEventStepsBackFromEmptyTrailingPeriod() {
        SportsGenericScoringService svc = buildScoringService();

        SportsMeta badminton = SportsMeta.builder().id(3L).name("Badminton").build();
        SportsTournamentConfig cfg = SportsTournamentConfig.builder().id(58L).sport(badminton).build();
        SportsAuctionTeam teamA = SportsAuctionTeam.builder().id(937L).teamName("Player A").build();
        SportsAuctionTeam teamB = SportsAuctionTeam.builder().id(938L).teamName("Player B").build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(1198L)
                .config(cfg)
                .status(MatchStatus.LIVE)
                .teamA(teamA)
                .teamB(teamB)
                .version(4L)
                .build();

        SportsMatchPeriodScore set1 = SportsMatchPeriodScore.builder()
                .id(1L).match(match).periodNumber(1).periodLabel("Set 1").scoreTeamA(21).scoreTeamB(15).build();
        SportsMatchPeriodScore set2Empty = SportsMatchPeriodScore.builder()
                .id(2L).match(match).periodNumber(2).periodLabel("Set 2").scoreTeamA(0).scoreTeamB(0).build();

        when(matchRepo.findById(1198L)).thenReturn(Optional.of(match));
        when(eventRepo.findByMatchIdAndIsUndoneFalseOrderByCreatedAt(1198L)).thenReturn(List.of());
        when(periodScoreRepo.findByMatchIdOrderByPeriodNumber(1198L))
                .thenReturn(List.of(set1, set2Empty))
                .thenReturn(List.of(set1));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var resp = svc.undoLastEvent(1198L);

        verify(periodScoreRepo).delete(set2Empty);
        assertThat(resp.eventType()).isEqualTo("UNDO_PERIOD");
        assertThat(resp.periodNumber()).isEqualTo(1);
    }

    @Test
    @DisplayName("replacePeriodScores recalculates winner & advances bracket when editing a completed match")
    void replacePeriodScoresRecalculatesCompletedMatchWinner() {
        SportsGenericScoringService svc = buildScoringService();

        SportsMeta badminton = SportsMeta.builder().id(3L).name("Badminton").build();
        SportsTournamentConfig cfg = SportsTournamentConfig.builder().id(58L).sport(badminton).build();
        SportsAuctionTeam teamA = SportsAuctionTeam.builder().id(937L).teamName("Player A").build();
        SportsAuctionTeam teamB = SportsAuctionTeam.builder().id(938L).teamName("Player B").build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(1205L)
                .config(cfg)
                .status(MatchStatus.COMPLETED)
                .teamA(teamA)
                .teamB(teamB)
                .winner(teamA)
                .winnerName("Player A")
                .winnerSide("A")
                .version(7L)
                .build();

        SportsMatchPeriodScore oldSet1 = SportsMatchPeriodScore.builder()
                .id(10L).match(match).periodNumber(1).periodLabel("Set 1").scoreTeamA(21).scoreTeamB(15).build();
        SportsMatchPeriodScore oldSet2 = SportsMatchPeriodScore.builder()
                .id(11L).match(match).periodNumber(2).periodLabel("Set 2").scoreTeamA(21).scoreTeamB(18).build();

        SportsMatchPeriodScore newSet1 = SportsMatchPeriodScore.builder()
                .id(10L).match(match).periodNumber(1).periodLabel("Set 1").scoreTeamA(15).scoreTeamB(21).build();
        SportsMatchPeriodScore newSet2 = SportsMatchPeriodScore.builder()
                .id(11L).match(match).periodNumber(2).periodLabel("Set 2").scoreTeamA(14).scoreTeamB(21).build();

        when(matchRepo.findById(1205L)).thenReturn(Optional.of(match));
        when(scoringConfigRepo.findByConfigId(58L)).thenReturn(Optional.empty());
        when(periodScoreRepo.findByMatchIdOrderByPeriodNumber(1205L))
                .thenReturn(List.of(oldSet1, oldSet2))
                .thenReturn(List.of(newSet1, newSet2))
                .thenReturn(List.of(newSet1, newSet2))
                .thenReturn(List.of(newSet1, newSet2));
        when(periodScoreRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        svc.replacePeriodScores(1205L, List.of(
                Map.of("periodNumber", 1, "scoreA", 15, "scoreB", 21),
                Map.of("periodNumber", 2, "scoreA", 14, "scoreB", 21)
        ));

        verify(bracketGenerator).applyResult(argThat(req ->
                req.matchId().equals(1205L)
                        && Long.valueOf(938L).equals(req.winnerTeamId())
                        && "B".equals(req.winnerSide())
        ));
        assertThat(match.getWinner()).isEqualTo(teamB);
        assertThat(match.getWinnerSide()).isEqualTo("B");
    }

    @Test
    @DisplayName("replacePeriodScores reopens completed set match when edited sets no longer meet win condition")
    void replacePeriodScoresReopensCompletedMatchWhenNoLongerWon() {
        SportsGenericScoringService svc = buildScoringService();

        SportsMeta badminton = SportsMeta.builder().id(3L).name("Badminton").build();
        SportsTournamentConfig cfg = SportsTournamentConfig.builder().id(58L).sport(badminton).build();
        SportsAuctionTeam teamA = SportsAuctionTeam.builder().id(937L).teamName("Player A").build();
        SportsAuctionTeam teamB = SportsAuctionTeam.builder().id(938L).teamName("Player B").build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(1206L)
                .config(cfg)
                .status(MatchStatus.COMPLETED)
                .teamA(teamA)
                .teamB(teamB)
                .winner(teamA)
                .winnerSide("A")
                .build();

        SportsMatchPeriodScore oldSet1 = SportsMatchPeriodScore.builder()
                .id(12L).match(match).periodNumber(1).periodLabel("Set 1").scoreTeamA(21).scoreTeamB(15).build();
        SportsMatchPeriodScore oldSet2 = SportsMatchPeriodScore.builder()
                .id(13L).match(match).periodNumber(2).periodLabel("Set 2").scoreTeamA(21).scoreTeamB(18).build();

        SportsMatchPeriodScore editedSet1 = SportsMatchPeriodScore.builder()
                .id(12L).match(match).periodNumber(1).periodLabel("Set 1").scoreTeamA(21).scoreTeamB(15).build();
        SportsMatchPeriodScore editedSet2 = SportsMatchPeriodScore.builder()
                .id(13L).match(match).periodNumber(2).periodLabel("Set 2").scoreTeamA(18).scoreTeamB(18).build();

        when(matchRepo.findById(1206L)).thenReturn(Optional.of(match));
        when(scoringConfigRepo.findByConfigId(58L)).thenReturn(Optional.empty());
        when(periodScoreRepo.findByMatchIdOrderByPeriodNumber(1206L))
                .thenReturn(List.of(oldSet1, oldSet2))
                .thenReturn(List.of(editedSet1, editedSet2))
                .thenReturn(List.of(editedSet1, editedSet2))
                .thenReturn(List.of(editedSet1, editedSet2));
        when(periodScoreRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        svc.replacePeriodScores(1206L, List.of(
                Map.of("periodNumber", 1, "scoreA", 21, "scoreB", 15),
                Map.of("periodNumber", 2, "scoreA", 18, "scoreB", 18)
        ));

        verify(bracketGenerator).revertResult(match);
        verify(bracketGenerator, never()).applyResult(any());
    }

    @Test
    @DisplayName("reopenMatch reverts completed generic match and records REOPEN_MATCH correction")
    void reopenMatchRevertsCompletedGenericMatch() {
        SportsGenericScoringService svc = buildScoringService();

        SportsMeta badminton = SportsMeta.builder().id(3L).name("Badminton").build();
        SportsTournamentConfig cfg = SportsTournamentConfig.builder().id(58L).sport(badminton).build();
        SportsAuctionTeam teamA = SportsAuctionTeam.builder().id(937L).teamName("Player A").build();
        SportsAuctionTeam teamB = SportsAuctionTeam.builder().id(938L).teamName("Player B").build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(1207L)
                .config(cfg)
                .status(MatchStatus.COMPLETED)
                .teamA(teamA)
                .teamB(teamB)
                .winner(teamA)
                .winnerSide("A")
                .version(2L)
                .build();

        when(matchRepo.findById(1207L)).thenReturn(Optional.of(match));
        when(scoringConfigRepo.findByConfigId(58L)).thenReturn(Optional.empty());
        when(periodScoreRepo.findByMatchIdOrderByPeriodNumber(1207L)).thenReturn(List.of());
        when(eventRepo.findByMatchIdAndIsUndoneFalseOrderByCreatedAt(1207L)).thenReturn(List.of());
        doAnswer(inv -> {
            match.setStatus(MatchStatus.LIVE);
            match.setWinner(null);
            return null;
        }).when(bracketGenerator).revertResult(match);
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var state = svc.reopenMatch(1207L, null, null, null);

        verify(bracketGenerator).revertResult(match);
        verify(correctionRepo).save(argThat(c -> "REOPEN_MATCH".equals(c.getCorrectionType())));
        assertThat(state.status()).isEqualTo("LIVE");
    }

    @Test
    @DisplayName("revertResult allows reopening when downstream LIVE match still holds placeholder slot")
    void revertResultAllowsReopenWhenLiveNextMatchStillHoldsPlaceholder() {
        SportsBracketGenerator gen = new SportsBracketGenerator(
                configRepo, groupRepo, matchRepo, standingRepo, teamRepo,
                seedingService, timeSlotAllocator, courtAllocator, auditService, tournamentRepo
        );

        SportsTournamentConfig cfg = SportsTournamentConfig.builder()
                .id(58L)
                .tournamentType(TournamentType.KNOCKOUT_SINGLE)
                .build();
        SportsAuctionTeam teamA = SportsAuctionTeam.builder().id(937L).teamName("Player A").build();
        SportsAuctionTeam teamB = SportsAuctionTeam.builder().id(938L).teamName("Satyanarayana Y").build();
        SportsAuctionTeam qf3Placeholder = SportsAuctionTeam.builder().id(961L).teamName("Quarter Final 3 (Winner)").build();

        SportsTournamentMatch nextSfMatch = SportsTournamentMatch.builder()
                .id(1203L)
                .config(cfg)
                .round(MatchRound.SEMI_FINAL)
                .matchNumber(14)
                .status(MatchStatus.LIVE)
                .teamA(qf3Placeholder)
                .winnerFeedFromMatchA(1200L)
                .placeholderTeamA("Quarter Final 3 (Winner)")
                .build();

        SportsTournamentMatch qfMatch = SportsTournamentMatch.builder()
                .id(1200L)
                .config(cfg)
                .round(MatchRound.QUARTER_FINAL)
                .matchNumber(11)
                .status(MatchStatus.COMPLETED)
                .teamA(teamA)
                .teamB(teamB)
                .winner(teamB)
                .winnerName("Satyanarayana Y")
                .winnerSide("B")
                .winnerAdvancesToMatchId(1203L)
                .build();

        when(matchRepo.findById(1203L)).thenReturn(Optional.of(nextSfMatch));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        gen.revertResult(qfMatch);

        assertThat(qfMatch.getStatus()).isEqualTo(MatchStatus.LIVE);
        assertThat(qfMatch.getWinner()).isNull();
        assertThat(nextSfMatch.getTeamA()).isNull();
    }

    @Test
    @DisplayName("validateVersionAndLease permits null token when requireActiveLease is false and previous lease expired")
    void concurrencySupportAllowsNullTokenAfterHistoricalLeaseExpires() {
        SportsScorerConcurrencySupport support = new SportsScorerConcurrencySupport(matchRepo, authService);
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(1208L)
                .version(5L)
                .scorerUserId(99L)
                .scorerFencingToken(3L)
                .scorerLeaseExpiresAt(java.time.LocalDateTime.now().minusMinutes(10))
                .build();

        support.validateVersionAndLease(match, 99L, 5L, null, false);
    }
}
