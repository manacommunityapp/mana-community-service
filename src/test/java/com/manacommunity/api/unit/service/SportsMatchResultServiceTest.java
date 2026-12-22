package com.manacommunity.api.unit.service;

import com.manacommunity.api.sports.dto.SportsMatchDetailResponse;
import com.manacommunity.api.sports.dto.SportsMatchResultDetailRequest;
import com.manacommunity.api.sports.dto.SportsMatchResultRequest;
import com.manacommunity.api.sports.model.MatchRound;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.ResultType;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.scheduler.SportsBracketGenerator;
import com.manacommunity.api.sports.scheduler.SportsMatchResultService;
import com.manacommunity.api.sports.scheduler.SportsTournamentConfig;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("SportsMatchResultService")
class SportsMatchResultServiceTest {

    @Mock SportsTournamentMatchRepository matchRepo;
    @Mock SportsMatchResultRepository resultRepo;
    @Mock SportsMatchInningsRepository inningsRepo;
    @Mock SportsBattingPerformanceRepository battingRepo;
    @Mock SportsBowlingPerformanceRepository bowlingRepo;
    @Mock SportsPlayerTournamentStatsRepository statsRepo;
    @Mock SportsAuctionTeamRepository teamRepo;
    @Mock SportsAuctionPlayerRepository playerRepo;
    @Mock SportsBracketGenerator bracketGenerator;
    @Mock SportsTournamentConfigRepository configRepo;
    @Mock SportsMatchBallEventRepository ballRepo;
    @Mock SportsScoringConfigRepository scoringConfigRepo;

    @InjectMocks SportsMatchResultService service;

    @Test
    @DisplayName("recordDetailedResult forwards winnerName and winnerSide for bracket advancement")
    void forwardsWinnerNameAndSide() {
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(10L)
                .tournamentName("Winter Open")
                .build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(55L)
                .config(config)
                .round(MatchRound.SEMI_FINAL)
                .matchNumber(1)
                .status(MatchStatus.SCHEDULED)
                .placeholderTeamA("Ananya")
                .placeholderTeamB("Meera")
                .build();

        when(matchRepo.findById(55L)).thenReturn(Optional.of(match));
        when(resultRepo.findByMatchId(55L)).thenReturn(Optional.empty());
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(resultRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SportsMatchResultDetailRequest req = new SportsMatchResultDetailRequest(
                55L,
                null,
                "WIN",
                "2",
                "0",
                null,
                null,
                "Game 1: 21-15; Game 2: 21-12",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                "Ananya",
                "A"
        );

        SportsMatchDetailResponse response = service.recordDetailedResult(req);

        ArgumentCaptor<SportsMatchResultRequest> captor = ArgumentCaptor.forClass(SportsMatchResultRequest.class);
        verify(bracketGenerator).applyResult(captor.capture());
        assertThat(captor.getValue().winnerName()).isEqualTo("Ananya");
        assertThat(captor.getValue().winnerSide()).isEqualTo("A");
        assertThat(match.getResultType()).isEqualTo(ResultType.WIN);
        assertThat(response).isNotNull();
    }

    @Test
    @DisplayName("recordToss transitions PUBLISHED match to LIVE and persists toss fields")
    void recordTossTransitionsPublishedToLive() {
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(12L)
                .tournamentName("Premier Cricket")
                .build();
        com.manacommunity.api.sports.model.SportsAuctionTeam teamA =
                com.manacommunity.api.sports.model.SportsAuctionTeam.builder().id(101L).teamName("Alpha").build();
        com.manacommunity.api.sports.model.SportsAuctionTeam teamB =
                com.manacommunity.api.sports.model.SportsAuctionTeam.builder().id(102L).teamName("Beta").build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(77L)
                .config(config)
                .teamA(teamA)
                .teamB(teamB)
                .round(MatchRound.LEAGUE_MATCH)
                .matchNumber(1)
                .status(MatchStatus.PUBLISHED)
                .build();

        when(matchRepo.findById(77L)).thenReturn(Optional.of(match));
        when(teamRepo.findById(101L)).thenReturn(Optional.of(teamA));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(resultRepo.findByMatchId(77L)).thenReturn(Optional.empty());
        when(resultRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(77L)).thenReturn(List.of());

        service.recordToss(77L, new com.manacommunity.api.sports.dto.SportsMatchTossRequest(101L, "BAT"));

        assertThat(match.getStatus()).isEqualTo(MatchStatus.LIVE);
        assertThat(match.getStartedAt()).isNotNull();
        assertThat(match.getTossWinner()).isEqualTo(teamA);
        assertThat(match.getTossDecision()).isEqualTo("BAT");
    }

    @Test
    @DisplayName("completeFromLiveScoring serializes valid JSON for extrasDetail and fallOfWickets on the final ball")
    void completeFromLiveScoringProducesValidJsonForInningsColumns() throws Exception {
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(60L)
                .tournamentName("Cricket U18")
                .build();
        var teamA = com.manacommunity.api.sports.model.SportsAuctionTeam.builder()
                .id(965L).teamName("Vijay Team").build();
        var teamB = com.manacommunity.api.sports.model.SportsAuctionTeam.builder()
                .id(968L).teamName("Team  Shreyas").build();
        var batterA = com.manacommunity.api.sports.model.SportsAuctionPlayer.builder()
                .id(54L).playerName("CH. Sriyansh").assignedTeam(teamA).build();
        var batterB = com.manacommunity.api.sports.model.SportsAuctionPlayer.builder()
                .id(43L).playerName("Vibhas Lochan").assignedTeam(teamB).build();
        var nonStrikerB = com.manacommunity.api.sports.model.SportsAuctionPlayer.builder()
                .id(71L).playerName("Lalith").assignedTeam(teamB).build();
        var fielderA = com.manacommunity.api.sports.model.SportsAuctionPlayer.builder()
                .id(75L).playerName("Vijay L").assignedTeam(teamA).build();

        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(1214L)
                .config(config)
                .teamA(teamA)
                .teamB(teamB)
                .round(MatchRound.FINAL)
                .matchNumber(3)
                .status(MatchStatus.LIVE)
                .tossWinner(teamB)
                .tossDecision("BOWL")
                .scoreTeamA("59/4 (7.6 ov)")
                .scoreTeamB("58/6 (8.0 ov)")
                .build();

        var ballInn1 = com.manacommunity.api.sports.scheduler.SportsMatchBallEvent.builder()
                .id(1L).match(match).inningsNumber(1).deliveryNumber(1).overNumber(0).ballNumber(1)
                .runsScored(4).extrasType("WIDE").extrasRuns(1).isBoundary(true)
                .batsman(batterA).bowler(batterB).totalRuns(59).totalWickets(4).totalOvers("7.6")
                .build();
        var ballInn2 = com.manacommunity.api.sports.scheduler.SportsMatchBallEvent.builder()
                .id(2L).match(match).inningsNumber(2).deliveryNumber(1).overNumber(7).ballNumber(6)
                .runsScored(0).extrasRuns(0).isWicket(true)
                .dismissalType(com.manacommunity.api.sports.model.DismissalType.RUN_OUT)
                .dismissedPlayer(batterB).fielder(fielderA)
                .batsman(batterB).nonStriker(nonStrikerB).bowler(batterA)
                .totalRuns(58).totalWickets(6).totalOvers("8.0")
                .build();

        when(matchRepo.findById(1214L)).thenReturn(Optional.of(match));
        when(ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(1214L))
                .thenReturn(List.of(ballInn1, ballInn2));
        when(playerRepo.findById(54L)).thenReturn(Optional.of(batterA));
        when(playerRepo.findById(43L)).thenReturn(Optional.of(batterB));
        when(playerRepo.findById(71L)).thenReturn(Optional.of(nonStrikerB));
        when(playerRepo.findById(75L)).thenReturn(Optional.of(fielderA));
        when(resultRepo.findByMatchId(1214L)).thenReturn(Optional.empty());
        when(resultRepo.save(any())).thenAnswer(inv -> {
            com.manacommunity.api.sports.scheduler.SportsMatchResult r = inv.getArgument(0);
            if (r.getId() == null) r.setId(420L);
            return r;
        });
        when(inningsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.completeFromLiveScoring(1214L, 6);

        ArgumentCaptor<com.manacommunity.api.sports.scheduler.SportsMatchInnings> innCaptor =
                ArgumentCaptor.forClass(com.manacommunity.api.sports.scheduler.SportsMatchInnings.class);
        verify(inningsRepo, times(2)).save(innCaptor.capture());

        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        for (var savedInn : innCaptor.getAllValues()) {
            assertThat(mapper.readTree(savedInn.getExtrasDetail()).isObject()).isTrue();
            assertThat(mapper.readTree(savedInn.getFallOfWickets()).isArray()).isTrue();
        }
    }

    @Test
    @DisplayName("recordDetailedResult synthesizes innings totals from overridden cricket score strings when balls are absent")
    void recordDetailedResultSynthesizesInningsOnOverride() {
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(15L)
                .tournamentName("Summer Cricket")
                .build();
        var teamA = com.manacommunity.api.sports.model.SportsAuctionTeam.builder()
                .id(201L).teamName("Titans").build();
        var teamB = com.manacommunity.api.sports.model.SportsAuctionTeam.builder()
                .id(202L).teamName("Royals").build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(888L)
                .config(config)
                .teamA(teamA)
                .teamB(teamB)
                .round(MatchRound.LEAGUE_MATCH)
                .matchNumber(2)
                .status(MatchStatus.LIVE)
                .build();

        when(matchRepo.findById(888L)).thenReturn(Optional.of(match));
        when(ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(888L)).thenReturn(List.of());
        when(resultRepo.findByMatchId(888L)).thenReturn(Optional.empty());
        when(resultRepo.save(any())).thenAnswer(inv -> {
            com.manacommunity.api.sports.scheduler.SportsMatchResult r = inv.getArgument(0);
            if (r.getId() == null) r.setId(900L);
            return r;
        });
        when(inningsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SportsMatchResultDetailRequest req = new SportsMatchResultDetailRequest(
                888L, 202L, "WIN", "95/4 (10.0 ov)", "96/3 (9.4 ov)", null,
                "Override after last ball issue", null, null, null,
                null, null, null, null, null, null, null, null, null,
                "Royals", "B"
        );

        service.recordDetailedResult(req);

        ArgumentCaptor<SportsMatchResultRequest> reqCaptor = ArgumentCaptor.forClass(SportsMatchResultRequest.class);
        verify(bracketGenerator).applyResult(reqCaptor.capture());
        assertThat(reqCaptor.getValue().runsTeamA()).isEqualTo(95);
        assertThat(reqCaptor.getValue().runsTeamB()).isEqualTo(96);

        ArgumentCaptor<com.manacommunity.api.sports.scheduler.SportsMatchInnings> innCaptor =
                ArgumentCaptor.forClass(com.manacommunity.api.sports.scheduler.SportsMatchInnings.class);
        verify(inningsRepo, times(2)).save(innCaptor.capture());
        assertThat(innCaptor.getAllValues())
                .extracting(com.manacommunity.api.sports.scheduler.SportsMatchInnings::getTotalRuns)
                .containsExactly(95, 96);
        assertThat(match.getWinMargin()).isEqualTo("Royals won by 7 wickets");
    }

    @Test
    @DisplayName("completeFromLiveScoring normalizes end-of-over 0.6 notation without failing NRR conversion")
    void completeFromLiveScoringNormalizesPointSixOvers() {
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(61L)
                .tournamentName("Cricket Flow")
                .build();
        var teamA = com.manacommunity.api.sports.model.SportsAuctionTeam.builder()
                .id(301L).teamName("Alpha").build();
        var teamB = com.manacommunity.api.sports.model.SportsAuctionTeam.builder()
                .id(302L).teamName("Beta").build();
        var batA = com.manacommunity.api.sports.model.SportsAuctionPlayer.builder()
                .id(11L).playerName("P1").assignedTeam(teamA).build();
        var batB = com.manacommunity.api.sports.model.SportsAuctionPlayer.builder()
                .id(12L).playerName("P2").assignedTeam(teamB).build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(1300L)
                .config(config)
                .teamA(teamA)
                .teamB(teamB)
                .round(MatchRound.LEAGUE_MATCH)
                .matchNumber(1)
                .status(MatchStatus.LIVE)
                .scoreTeamA("12/0 (0.6 ov)")
                .scoreTeamB("13/0 (0.4 ov)")
                .build();
        List<com.manacommunity.api.sports.scheduler.SportsMatchBallEvent> allBalls = new java.util.ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            allBalls.add(com.manacommunity.api.sports.scheduler.SportsMatchBallEvent.builder()
                    .id((long) i).match(match).inningsNumber(1).deliveryNumber(i).overNumber(0).ballNumber(i)
                    .runsScored(2).extrasRuns(0).batsman(batA).bowler(batB)
                    .totalRuns(i * 2).totalWickets(0).totalOvers("0." + i).build());
        }
        for (int i = 1; i <= 4; i++) {
            allBalls.add(com.manacommunity.api.sports.scheduler.SportsMatchBallEvent.builder()
                    .id((long) (10 + i)).match(match).inningsNumber(2).deliveryNumber(i).overNumber(0).ballNumber(i)
                    .runsScored(i == 4 ? 4 : 3).extrasRuns(0).batsman(batB).bowler(batA)
                    .totalRuns(i == 4 ? 13 : i * 3).totalWickets(0).totalOvers("0." + i).build());
        }

        when(matchRepo.findById(1300L)).thenReturn(Optional.of(match));
        when(ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(1300L)).thenReturn(allBalls);
        when(playerRepo.findById(11L)).thenReturn(Optional.of(batA));
        when(playerRepo.findById(12L)).thenReturn(Optional.of(batB));
        when(resultRepo.findByMatchId(1300L)).thenReturn(Optional.empty());
        when(resultRepo.save(any())).thenAnswer(inv -> {
            com.manacommunity.api.sports.scheduler.SportsMatchResult r = inv.getArgument(0);
            if (r.getId() == null) r.setId(901L);
            return r;
        });
        when(inningsRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.completeFromLiveScoring(1300L, 6);

        ArgumentCaptor<SportsMatchResultRequest> reqCaptor = ArgumentCaptor.forClass(SportsMatchResultRequest.class);
        verify(bracketGenerator).applyResult(reqCaptor.capture());
        assertThat(reqCaptor.getValue().oversTeamAStr()).isEqualTo("1.0");
        assertThat(reqCaptor.getValue().oversTeamBStr()).isEqualTo("0.4");
    }

    @Test
    @DisplayName("getMatchDetail builds full batting and bowling scorecard from live ball events when saved innings are missing")
    void getMatchDetailBuildsScorecardFromLiveBallsWhenInningsMissing() {
        SportsTournamentConfig config = SportsTournamentConfig.builder()
                .id(62L)
                .tournamentName("U18 Cricket")
                .build();
        var teamA = com.manacommunity.api.sports.model.SportsAuctionTeam.builder()
                .id(966L).teamName("Shreyansh Team").build();
        var teamB = com.manacommunity.api.sports.model.SportsAuctionTeam.builder()
                .id(965L).teamName("Vijay Team").build();
        var batA = com.manacommunity.api.sports.model.SportsAuctionPlayer.builder()
                .id(201L).playerName("Shreyansh").assignedTeam(teamA).build();
        var batB = com.manacommunity.api.sports.model.SportsAuctionPlayer.builder()
                .id(202L).playerName("Vijay L").assignedTeam(teamB).build();
        SportsTournamentMatch match = SportsTournamentMatch.builder()
                .id(1212L)
                .config(config)
                .teamA(teamA)
                .teamB(teamB)
                .round(MatchRound.SEMI_FINAL)
                .matchNumber(1)
                .status(MatchStatus.COMPLETED)
                .tossWinner(teamB)
                .tossDecision("BAT")
                .winner(teamB)
                .winnerName("Vijay Team")
                .scoreTeamA("29/5 (7.5 ov)")
                .scoreTeamB("76/2 (7.6 ov)")
                .build();

        List<com.manacommunity.api.sports.scheduler.SportsMatchBallEvent> balls = new java.util.ArrayList<>();
        balls.add(com.manacommunity.api.sports.scheduler.SportsMatchBallEvent.builder()
                .id(1L).match(match).inningsNumber(1).deliveryNumber(1).overNumber(0).ballNumber(1)
                .runsScored(6).extrasRuns(0).isSix(true).batsman(batB).bowler(batA)
                .totalRuns(76).totalWickets(2).totalOvers("7.6").build());
        balls.add(com.manacommunity.api.sports.scheduler.SportsMatchBallEvent.builder()
                .id(2L).match(match).inningsNumber(2).deliveryNumber(1).overNumber(0).ballNumber(1)
                .runsScored(4).extrasRuns(0).isBoundary(true).batsman(batA).bowler(batB)
                .totalRuns(29).totalWickets(5).totalOvers("7.5").build());

        when(matchRepo.findById(1212L)).thenReturn(Optional.of(match));
        when(resultRepo.findByMatchId(1212L)).thenReturn(Optional.empty());
        when(ballRepo.findByMatchIdAndIsUndoneFalseOrderByDeliveryNumber(1212L)).thenReturn(balls);

        SportsMatchDetailResponse detail = service.getMatchDetail(1212L);

        assertThat(detail.innings()).hasSize(2);
        assertThat(detail.tossWinnerName()).isEqualTo("Vijay Team");
        assertThat(detail.tossDecision()).isEqualTo("BAT");
        assertThat(detail.innings().get(0).battingTeamName()).isEqualTo("Vijay Team");
        assertThat(detail.innings().get(0).totalRuns()).isEqualTo(76);
        assertThat(detail.innings().get(0).totalOvers()).isEqualTo("8.0");
        assertThat(detail.innings().get(0).batting()).extracting(SportsMatchDetailResponse.BattingRow::playerName).containsExactly("Vijay L");
        assertThat(detail.innings().get(1).battingTeamName()).isEqualTo("Shreyansh Team");
        assertThat(detail.innings().get(1).totalRuns()).isEqualTo(29);
        assertThat(detail.innings().get(1).totalOvers()).isEqualTo("7.5");
        assertThat(detail.innings().get(1).bowling()).extracting(SportsMatchDetailResponse.BowlingRow::playerName).containsExactly("Vijay L");
    }
}
