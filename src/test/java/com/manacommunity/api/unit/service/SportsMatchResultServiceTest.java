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
}
