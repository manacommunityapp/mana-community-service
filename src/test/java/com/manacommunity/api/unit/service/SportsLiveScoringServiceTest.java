package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.sports.dto.BallEventRequest;
import com.manacommunity.api.sports.dto.BallEventResponse;
import com.manacommunity.api.sports.dto.EditBallRequest;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.scheduler.SportsScoringCorrection;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsMatchBallEventRepository;
import com.manacommunity.api.sports.repository.SportsScoringCommandRepository;
import com.manacommunity.api.sports.repository.SportsScoringCorrectionRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.repository.SportsScoringConfigRepository;
import com.manacommunity.api.sports.scheduler.SportsLiveScoringService;
import com.manacommunity.api.sports.scheduler.SportsMatchBallEvent;
import com.manacommunity.api.sports.scheduler.SportsScoringCommand;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.sports.service.SportsScoringAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("SportsLiveScoringService Tests")
class SportsLiveScoringServiceTest {

    @Mock
    private SportsMatchBallEventRepository ballRepo;

    @Mock
    private SportsTournamentMatchRepository matchRepo;

    @Mock
    private SportsAuctionPlayerRepository playerRepo;

    @Mock
    private SportsScoringCommandRepository commandRepo;

    @Mock
    private SportsScoringCorrectionRepository correctionRepo;

    @Mock
    private SportsScoringAuthorizationService authService;

    @Mock
    private SportsScoringConfigRepository scoringConfigRepo;

    @Mock
    private com.manacommunity.api.sports.scheduler.SportsMatchResultService matchResultService;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private SportsLiveScoringService liveScoringService;

    private SportsTournamentMatch match;
    private SportsAuctionTeam teamA;
    private SportsAuctionTeam teamB;
    private SportsAuctionPlayer batsman;
    private SportsAuctionPlayer bowler;

    @BeforeEach
    void setUp() {
        teamA = SportsAuctionTeam.builder().id(1L).teamName("Mumbai Warriors").build();
        teamB = SportsAuctionTeam.builder().id(2L).teamName("Chennai Stars").build();

        match = SportsTournamentMatch.builder()
                .id(100L)
                .teamA(teamA)
                .teamB(teamB)
                .status(MatchStatus.LIVE)
                .scoreTeamA("0/0 (0.0 ov)")
                .scoreTeamB("0/0 (0.0 ov)")
                .build();

        batsman = SportsAuctionPlayer.builder().id(10L).playerName("Rohit").build();
        bowler = SportsAuctionPlayer.builder().id(20L).playerName("Bumrah").build();
    }

    @Test
    @DisplayName("Recording first ball updates match score and stores command idempotency record")
    void recordFirstBallSuccess() {
        UUID commandId = UUID.randomUUID();
        BallEventRequest req = new BallEventRequest(
                100L, 1, 10L, null, 20L,
                4, true, false, null, 0,
                false, null, null, null, "Great boundary!", commandId
        );

        when(commandRepo.findByCommandId(commandId)).thenReturn(Optional.empty());
        when(matchRepo.findById(100L)).thenReturn(Optional.of(match));
        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 1))
                .thenReturn(Collections.emptyList());
        when(playerRepo.findById(10L)).thenReturn(Optional.of(batsman));
        when(playerRepo.findById(20L)).thenReturn(Optional.of(bowler));

        BallEventResponse resp = liveScoringService.recordBall(req, 501L);

        assertThat(resp).isNotNull();
        assertThat(resp.runsScored()).isEqualTo(4);
        assertThat(resp.totalRuns()).isEqualTo(4);
        assertThat(resp.totalOvers()).isEqualTo("0.1");
        assertThat(resp.isBoundary()).isTrue();

        verify(authService).validateScorerForMatch(100L, 501L);
        verify(ballRepo).save(any(SportsMatchBallEvent.class));
        verify(matchRepo).save(match);
        assertThat(match.getScoreTeamA()).isEqualTo("4/0 (0.1 ov)");

        // Verifies idempotency command was stored
        ArgumentCaptor<SportsScoringCommand> cmdCaptor = ArgumentCaptor.forClass(SportsScoringCommand.class);
        verify(commandRepo).save(cmdCaptor.capture());
        assertThat(cmdCaptor.getValue().getCommandId()).isEqualTo(commandId);
        assertThat(cmdCaptor.getValue().getAppliedBy()).isEqualTo(501L);
    }

    @Test
    @DisplayName("Idempotent ball request returns cached snapshot without re-applying")
    void recordBallDuplicateCommandIdReturnsSnapshot() throws Exception {
        UUID commandId = UUID.randomUUID();
        BallEventRequest req = new BallEventRequest(
                100L, 1, 10L, null, 20L,
                6, false, true, null, 0,
                false, null, null, null, "Six!", commandId
        );

        BallEventResponse cachedResponse = new BallEventResponse(
                55L, 100L, 1, 0, 1, 1,
                6, false, true, null, 0,
                false, null, null, null, null, null,
                10L, "Rohit", null, null, 20L, "Bumrah",
                6, 0, "0.1", "Six!", "2026-11-04T12:00:00"
        );

        SportsScoringCommand existingCmd = SportsScoringCommand.builder()
                .commandId(commandId)
                .responseSnapshot(objectMapper.writeValueAsString(cachedResponse))
                .build();

        when(commandRepo.findByCommandId(commandId)).thenReturn(Optional.of(existingCmd));

        BallEventResponse resp = liveScoringService.recordBall(req, 501L);

        assertThat(resp.id()).isEqualTo(55L);
        assertThat(resp.runsScored()).isEqualTo(6);
        assertThat(resp.isSix()).isTrue();

        // No new ball event should be saved
        verify(ballRepo, never()).save(any());
        verify(matchRepo, never()).save(any());
    }

    @Test
    @DisplayName("Undoing the sole ball in an innings resets score to 0/0 (0.0 ov)")
    void undoSoleBallResetsToZero() {
        SportsMatchBallEvent soleBall = SportsMatchBallEvent.builder()
                .id(1L)
                .match(match)
                .inningsNumber(1)
                .deliveryNumber(1)
                .totalRuns(4)
                .totalWickets(0)
                .totalOvers("0.1")
                .batsman(batsman)
                .bowler(bowler)
                .createdBy(501L)
                .build();

        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 1))
                .thenReturn(new ArrayList<>(List.of(soleBall)));

        BallEventResponse response = liveScoringService.undoLastBall(100L, 1);

        assertThat(response).isNotNull();
        assertThat(soleBall.getIsUndone()).isTrue();
        verify(ballRepo).save(soleBall);

        // Core fix verification: Match score resets to 0/0 (0.0 ov) instead of staying at 4/0
        assertThat(match.getScoreTeamA()).isEqualTo("0/0 (0.0 ov)");
        verify(matchRepo).save(match);
        verify(correctionRepo).save(any());
    }

    @Test
    @DisplayName("Toss logic accurately identifies batting team order")
    void tossDeterminationIdentifiesBattingTeam() {
        // Case: Team B wins toss and elects to BOWL -> Team A bats first
        match.setTossWinner(teamB);
        match.setTossDecision("BOWL");

        assertThat(liveScoringService.isTeamABatting(match, 1)).isTrue();
        assertThat(liveScoringService.isTeamABatting(match, 2)).isFalse();

        // Case: Team B wins toss and elects to BAT -> Team B bats first
        match.setTossDecision("BAT");
        assertThat(liveScoringService.isTeamABatting(match, 1)).isFalse();
        assertThat(liveScoringService.isTeamABatting(match, 2)).isTrue();
    }

    @Test
    @DisplayName("getMatchState resolves teamACaptainName and teamBCaptainName")
    void getMatchStateIncludesCaptainNames() {
        AppUser parentAccount = new AppUser();
        parentAccount.setId(99L);
        parentAccount.setFullName("Arun Kumar");

        AppUser captainUserB = new AppUser();
        captainUserB.setId(100L);
        captainUserB.setFullName("Gowtham Nettem");

        teamA.setOwnerName("Vijay L");
        teamA.setCaptainUser(parentAccount);
        teamB.setOwnerName(null);
        teamB.setCaptainUser(captainUserB);

        when(matchRepo.findById(100L)).thenReturn(Optional.of(match));

        SportsLiveMatchStateResponse state = liveScoringService.getMatchState(100L);

        assertThat(state.teamACaptainName()).isEqualTo("Vijay L");
        assertThat(state.teamBCaptainName()).isEqualTo("Gowtham Nettem");
    }

    @Test
    @DisplayName("editBall updates earlier delivery batter/runs and recalculates subsequent balls")
    void editBallUpdatesBatterAndRecalculatesInnings() {
        SportsAuctionPlayer replacementBatter = SportsAuctionPlayer.builder()
                .id(11L).playerName("Virat").assignedTeam(teamA).build();
        SportsAuctionPlayer nonStriker = SportsAuctionPlayer.builder()
                .id(12L).playerName("Gill").assignedTeam(teamA).build();
        batsman.setAssignedTeam(teamA);
        bowler.setAssignedTeam(teamB);

        SportsMatchBallEvent ball1 = SportsMatchBallEvent.builder()
                .id(101L).match(match).inningsNumber(1).deliveryNumber(1).overNumber(0).ballNumber(1)
                .runsScored(1).extrasRuns(0).totalRuns(1).totalWickets(0).totalOvers("0.1")
                .batsman(batsman).nonStriker(nonStriker).bowler(bowler).isUndone(false).build();
        SportsMatchBallEvent ball2 = SportsMatchBallEvent.builder()
                .id(102L).match(match).inningsNumber(1).deliveryNumber(2).overNumber(0).ballNumber(2)
                .runsScored(4).extrasRuns(0).totalRuns(5).totalWickets(0).totalOvers("0.2")
                .batsman(nonStriker).nonStriker(batsman).bowler(bowler).isUndone(false).build();

        when(matchRepo.findById(100L)).thenReturn(Optional.of(match));
        when(ballRepo.findById(101L)).thenReturn(Optional.of(ball1));
        when(playerRepo.findById(11L)).thenReturn(Optional.of(replacementBatter));
        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 1))
                .thenReturn(new ArrayList<>(List.of(ball1, ball2)));

        EditBallRequest editReq = new EditBallRequest(
                1, 11L, null, null, 6, true, true, null, 0, false, null, null, null,
                null, "Wrong batsman & runs corrected", null, null);

        BallEventResponse resp = liveScoringService.editBall(100L, 101L, editReq, 501L);

        assertThat(resp.batsmanId()).isEqualTo(11L);
        assertThat(resp.batsmanName()).isEqualTo("Virat");
        assertThat(resp.runsScored()).isEqualTo(6);
        assertThat(ball1.getTotalRuns()).isEqualTo(6);
        assertThat(ball2.getTotalRuns()).isEqualTo(10);
        assertThat(ball2.getTotalOvers()).isEqualTo("0.2");
        assertThat(match.getScoreTeamA()).isEqualTo("10/0 (0.2 ov)");

        ArgumentCaptor<SportsScoringCorrection> corrCaptor = ArgumentCaptor.forClass(SportsScoringCorrection.class);
        verify(correctionRepo).save(corrCaptor.capture());
        assertThat(corrCaptor.getValue().getCorrectionType()).isEqualTo("EDIT_BALL");
        assertThat(corrCaptor.getValue().getOriginalEventId()).isEqualTo(101L);
    }

    @Test
    @DisplayName("editBall in innings 1 of COMPLETED match recomputes totals and re-completes when innings 2 is decided")
    void editBallInInnings1OfCompletedMatchRecomputesOutcome() {
        batsman.setAssignedTeam(teamA);
        bowler.setAssignedTeam(teamB);
        match.setStatus(MatchStatus.COMPLETED);

        SportsMatchBallEvent inn1Ball = SportsMatchBallEvent.builder()
                .id(201L).match(match).inningsNumber(1).deliveryNumber(1).overNumber(0).ballNumber(1)
                .runsScored(4).extrasRuns(0).totalRuns(4).totalWickets(0).totalOvers("0.1")
                .batsman(batsman).bowler(bowler).isUndone(false).build();
        SportsMatchBallEvent inn2Ball = SportsMatchBallEvent.builder()
                .id(202L).match(match).inningsNumber(2).deliveryNumber(1).overNumber(0).ballNumber(1)
                .runsScored(6).extrasRuns(0).totalRuns(6).totalWickets(0).totalOvers("0.1")
                .batsman(bowler).bowler(batsman).isUndone(false).build();

        when(matchRepo.findById(100L)).thenReturn(Optional.of(match));
        when(ballRepo.findById(201L)).thenReturn(Optional.of(inn1Ball));
        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 1))
                .thenReturn(new ArrayList<>(List.of(inn1Ball)));
        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 2))
                .thenReturn(new ArrayList<>(List.of(inn2Ball)));

        EditBallRequest editReq = new EditBallRequest(
                1, null, null, null, 2, false, false, null, 0, false, null, null, null,
                null, "Downgrade 4 to 2", null, null);

        liveScoringService.editBall(100L, 201L, editReq, 501L);

        verify(matchResultService).reopenForScoreAdjustment(match);
        verify(matchResultService).completeFromLiveScoring(eq(100L), eq(6));
        verify(matchResultService, never()).clearDownstreamAdvancement(any());
        assertThat(match.getScoreTeamA()).isEqualTo("2/0 (0.1 ov)");
    }

    @Test
    @DisplayName("editBall in completed match reopens and clears downstream when chasing target is no longer reached")
    void editBallInCompletedMatchReopensWhenTargetNoLongerReached() {
        batsman.setAssignedTeam(teamA);
        bowler.setAssignedTeam(teamB);
        match.setStatus(MatchStatus.COMPLETED);

        SportsMatchBallEvent inn1Ball = SportsMatchBallEvent.builder()
                .id(301L).match(match).inningsNumber(1).deliveryNumber(1).overNumber(0).ballNumber(1)
                .runsScored(6).extrasRuns(0).totalRuns(6).totalWickets(0).totalOvers("0.1")
                .batsman(batsman).bowler(bowler).isUndone(false).build();
        SportsMatchBallEvent inn2Ball = SportsMatchBallEvent.builder()
                .id(302L).match(match).inningsNumber(2).deliveryNumber(1).overNumber(0).ballNumber(1)
                .runsScored(6).extrasRuns(0).totalRuns(6).totalWickets(0).totalOvers("0.1")
                .batsman(bowler).bowler(batsman).isUndone(false).build();

        when(matchRepo.findById(100L)).thenReturn(Optional.of(match));
        when(ballRepo.findById(302L)).thenReturn(Optional.of(inn2Ball));
        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 2))
                .thenReturn(new ArrayList<>(List.of(inn2Ball)));
        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 1))
                .thenReturn(new ArrayList<>(List.of(inn1Ball)));

        EditBallRequest editReq = new EditBallRequest(
                2, null, null, null, 2, false, false, null, 0, false, null, null, null,
                null, "Chasing boundary reduced to 2", null, null);

        liveScoringService.editBall(100L, 302L, editReq, 501L);

        verify(matchResultService).reopenForScoreAdjustment(match);
        verify(matchResultService, never()).completeFromLiveScoring(any(), anyInt());
        verify(matchResultService).clearDownstreamAdvancement(match);
    }

    @Test
    @DisplayName("Opening wide of over 2 after 0.6 is tagged to over 2 and isolated from over 1 in thisOver")
    void wideAfterCompletedOverStartsOver2Cleanly() {
        List<SportsMatchBallEvent> existing = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            existing.add(SportsMatchBallEvent.builder()
                    .id((long) i).match(match).inningsNumber(1).overNumber(0).ballNumber(i).deliveryNumber(i)
                    .runsScored(1).extrasRuns(0).totalRuns(i).totalWickets(0).totalOvers("0." + i)
                    .batsman(batsman).bowler(bowler).isUndone(false).build());
        }

        when(matchRepo.findById(100L)).thenReturn(Optional.of(match));
        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 1))
                .thenReturn(existing);
        when(playerRepo.findById(10L)).thenReturn(Optional.of(batsman));
        when(playerRepo.findById(20L)).thenReturn(Optional.of(bowler));
        when(ballRepo.save(any())).thenAnswer(inv -> {
            SportsMatchBallEvent e = inv.getArgument(0);
            if (e.getId() == null) e.setId(7L);
            return e;
        });

        BallEventRequest wideReq = new BallEventRequest(
                100L, 1, 10L, null, 20L,
                0, false, false, "WIDE", 1,
                false, null, null, null, null, UUID.randomUUID()
        );
        BallEventResponse resp = liveScoringService.recordBall(wideReq, 501L);

        assertThat(resp.overNumber()).isEqualTo(1);
        assertThat(resp.totalOvers()).isEqualTo("0.6");
        assertThat(resp.totalRuns()).isEqualTo(7);

        SportsMatchBallEvent wideSaved = SportsMatchBallEvent.builder()
                .id(7L).match(match).inningsNumber(1).overNumber(1).ballNumber(6).deliveryNumber(7)
                .runsScored(0).extrasType("WIDE").extrasRuns(1).totalRuns(7).totalWickets(0).totalOvers("0.6")
                .batsman(batsman).bowler(bowler).isUndone(false).build();
        List<SportsMatchBallEvent> allBalls = new ArrayList<>(existing);
        allBalls.add(wideSaved);
        when(ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(100L)).thenReturn(allBalls);

        var state = liveScoringService.getMatchState(100L);
        assertThat(state.innings1().thisOver()).containsExactly("1wd");
    }

    @Test
    @DisplayName("reopenMatch transitions COMPLETED match back to LIVE while keeping existing deliveries")
    void reopenMatchPreservesDeliveriesAndSetsLive() {
        match.setStatus(MatchStatus.COMPLETED);
        match.setWinner(teamA);
        match.setWinnerName("Alpha XI");
        match.setWinMargin("Alpha XI won by 10 runs");
        match.setResultType(com.manacommunity.api.sports.model.ResultType.WIN);

        SportsMatchBallEvent ball1 = SportsMatchBallEvent.builder()
                .id(11L).match(match).inningsNumber(1).deliveryNumber(1).overNumber(0).ballNumber(1)
                .runsScored(4).extrasRuns(0).totalRuns(4).totalWickets(0).totalOvers("0.1")
                .batsman(batsman).bowler(bowler).isUndone(false).build();
        when(matchRepo.findById(100L)).thenReturn(Optional.of(match));
        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 1))
                .thenReturn(List.of(ball1));
        when(ballRepo.findByMatchIdAndInningsNumberAndIsUndoneFalseOrderByDeliveryNumber(100L, 2))
                .thenReturn(List.of());

        liveScoringService.reopenMatch(100L, 501L, null, null);

        verify(matchResultService).reopenForCorrection(match);
        verify(ballRepo, never()).delete(any());
        assertThat(match.getStatus()).isEqualTo(MatchStatus.LIVE);
        assertThat(match.getWinner()).isNull();
        assertThat(match.getScoreTeamA()).isEqualTo("4/0 (0.1 ov)");
    }
}
