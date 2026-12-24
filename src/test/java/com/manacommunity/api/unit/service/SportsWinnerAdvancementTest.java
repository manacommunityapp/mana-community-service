package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.sports.dto.SportsMatchParticipantsUpdateRequest;
import com.manacommunity.api.sports.dto.SportsMatchResponse;
import com.manacommunity.api.sports.dto.SportsMatchResultRequest;
import com.manacommunity.api.sports.model.MatchRound;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.scheduler.SportsBracketGenerator;
import com.manacommunity.api.sports.scheduler.SportsGroupTeamStanding;
import com.manacommunity.api.sports.scheduler.SportsTournamentConfig;
import com.manacommunity.api.sports.scheduler.SportsTournamentGroup;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.sports.scheduler.SportsTournamentSchedulerService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("SportsWinnerAdvancementTest - Winner advancement and placeholder resolution")
class SportsWinnerAdvancementTest {

    @Mock SportsTournamentConfigRepository configRepo;
    @Mock SportsTournamentMatchRepository matchRepo;
    @Mock SportsTournamentGroupRepository groupRepo;
    @Mock SportsGroupTeamStandingRepository standingRepo;
    @Mock SportsAuctionTeamRepository teamRepo;
    @Mock SportsTournamentRepository tournamentRepo;
    @Mock SportsVenueRepository venueRepo;
    @Mock SportsCourtRepository courtRepo;
    @Mock AuditService auditService;

    @InjectMocks SportsBracketGenerator bracketGenerator;
    @InjectMocks SportsTournamentSchedulerService schedulerService;

    @Test
    @DisplayName("bracketGenerator.applyResult advances winner into downstream match with Round of 32 Match 6 (Winner) placeholder")
    void testAdvanceWinnerIntoDownstreamMatch() {
        SportsTournamentConfig config = new SportsTournamentConfig();
        config.setId(10L);

        SportsAuctionTeam teamA = SportsAuctionTeam.builder().id(101L).teamName("Team Alpha").build();
        SportsAuctionTeam teamB = SportsAuctionTeam.builder().id(102L).teamName("Team Beta").build();

        SportsTournamentMatch feederMatch = SportsTournamentMatch.builder()
                .id(106L)
                .config(config)
                .round(MatchRound.ROUND_OF_32)
                .matchNumber(6)
                .teamA(teamA)
                .teamB(teamB)
                .winnerAdvancesToMatchId(203L)
                .scheduledAt(LocalDateTime.now())
                .status(MatchStatus.SCHEDULED)
                .build();

        SportsTournamentMatch downstreamMatch = SportsTournamentMatch.builder()
                .id(203L)
                .config(config)
                .round(MatchRound.ROUND_OF_16)
                .matchNumber(3)
                .winnerFeedFromMatchA(106L)
                .placeholderTeamA("Round of 32 Match 6 (Winner)")
                .placeholderTeamB("Round of 32 Match 7 (Winner)")
                .matchNotes("{\"homeName\":\"Round of 32 Match 6 (Winner)\",\"awayName\":\"Round of 32 Match 7 (Winner)\",\"groupName\":\"ROUND_OF_16\"}")
                .scheduledAt(LocalDateTime.now().plusDays(1))
                .status(MatchStatus.SCHEDULED)
                .build();

        when(matchRepo.findById(106L)).thenReturn(Optional.of(feederMatch));
        when(teamRepo.findById(101L)).thenReturn(Optional.of(teamA));
        when(matchRepo.findById(203L)).thenReturn(Optional.of(downstreamMatch));
        when(matchRepo.save(any(SportsTournamentMatch.class))).thenAnswer(inv -> inv.getArgument(0));

        SportsMatchResultRequest request = new SportsMatchResultRequest(
                106L, 101L, "2", "0", "Played well", null, null, null, null, "Team Alpha", "A"
        );

        bracketGenerator.applyResult(request);

        assertThat(feederMatch.getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(feederMatch.getWinner()).isEqualTo(teamA);
        assertThat(feederMatch.getWinnerName()).isEqualTo("Team Alpha");

        assertThat(downstreamMatch.getTeamA()).isEqualTo(teamA);
        assertThat(downstreamMatch.getPlaceholderTeamA()).isEqualTo("Team Alpha");
        assertThat(downstreamMatch.getMatchNotes()).contains("\"homeName\":\"Team Alpha\"");
    }

    @Test
    @DisplayName("schedulerService.toMatchResponse resolves feeder winner when downstream match has placeholder")
    void testToMatchResponseResolvesFeederWinner() {
        SportsAuctionTeam teamAlpha = SportsAuctionTeam.builder().id(101L).teamName("Team Alpha").build();

        SportsTournamentMatch feederMatch = SportsTournamentMatch.builder()
                .id(106L)
                .round(MatchRound.ROUND_OF_32)
                .matchNumber(6)
                .teamA(teamAlpha)
                .winner(teamAlpha)
                .winnerName("Team Alpha")
                .status(MatchStatus.COMPLETED)
                .build();

        SportsTournamentMatch downstreamMatch = SportsTournamentMatch.builder()
                .id(203L)
                .round(MatchRound.ROUND_OF_16)
                .matchNumber(3)
                .winnerFeedFromMatchA(106L)
                .placeholderTeamA("Round of 32 Match 6 (Winner)")
                .placeholderTeamB("Round of 32 Match 7 (Winner)")
                .matchNotes("{\"homeName\":\"Round of 32 Match 6 (Winner)\",\"awayName\":\"Round of 32 Match 7 (Winner)\",\"groupName\":\"ROUND_OF_16\"}")
                .scheduledAt(LocalDateTime.of(2026, 11, 20, 10, 0))
                .status(MatchStatus.SCHEDULED)
                .build();

        when(matchRepo.findById(106L)).thenReturn(Optional.of(feederMatch));

        SportsMatchResponse response = schedulerService.toMatchResponse(downstreamMatch);

        assertThat(response.teamAName()).isEqualTo("Team Alpha");
        assertThat(response.teamBName()).isEqualTo("Round of 32 Match 7 (Winner)");
    }

    @Test
    @DisplayName("updateKnockoutMatchParticipants assigns finalists on FINAL match and syncs matchNotes")
    void testUpdateParticipantsOnFinalMatch() {
        SportsTournamentConfig config = new SportsTournamentConfig();
        config.setId(20L);

        SportsAuctionTeam finalistA = SportsAuctionTeam.builder().id(201L).teamName("Ananya").build();
        SportsAuctionTeam finalistB = SportsAuctionTeam.builder().id(202L).teamName("Diya").build();

        SportsTournamentMatch finalMatch = SportsTournamentMatch.builder()
                .id(501L)
                .config(config)
                .round(MatchRound.FINAL)
                .matchNumber(7)
                .placeholderTeamA("Semi-Final 1 (Winner)")
                .placeholderTeamB("Semi-Final 2 (Winner)")
                .matchNotes("{\"homeName\":\"Semi-Final 1 (Winner)\",\"awayName\":\"Semi-Final 2 (Winner)\",\"groupName\":\"FINAL\"}")
                .scheduledAt(LocalDateTime.of(2026, 12, 24, 18, 0))
                .status(MatchStatus.PUBLISHED)
                .build();

        when(matchRepo.findById(501L)).thenReturn(Optional.of(finalMatch));
        when(configRepo.findById(20L)).thenReturn(Optional.of(config));
        when(teamRepo.findByConfigIdOrderByTeamName(20L)).thenReturn(List.of(finalistA, finalistB));
        when(teamRepo.findById(201L)).thenReturn(Optional.of(finalistA));
        when(teamRepo.findById(202L)).thenReturn(Optional.of(finalistB));
        when(groupRepo.findByConfigIdOrderByGroupOrder(20L)).thenReturn(List.of());
        when(matchRepo.findByConfigId(20L)).thenReturn(List.of(finalMatch));
        when(matchRepo.save(any(SportsTournamentMatch.class))).thenAnswer(inv -> inv.getArgument(0));

        SportsMatchResponse updated = schedulerService.updateKnockoutMatchParticipants(
                501L,
                new SportsMatchParticipantsUpdateRequest(201L, 202L, null, false)
        );

        assertThat(updated.teamAId()).isEqualTo(201L);
        assertThat(updated.teamAName()).isEqualTo("Ananya");
        assertThat(updated.teamBId()).isEqualTo(202L);
        assertThat(updated.teamBName()).isEqualTo("Diya");
        assertThat(finalMatch.getPlaceholderTeamA()).isNull();
        assertThat(finalMatch.getPlaceholderTeamB()).isNull();
        assertThat(finalMatch.getMatchNotes()).contains("\"homeName\":\"Ananya\"").contains("\"awayName\":\"Diya\"");
    }

    @Test
    @DisplayName("updateKnockoutMatchParticipants supports single-side update on pre-score LIVE match and rejects placeholder team")
    void testSingleSideUpdateOnPreScoreLiveMatchAndRejectPlaceholder() {
        SportsTournamentConfig config = new SportsTournamentConfig();
        config.setId(21L);

        SportsAuctionTeam sfWinner = SportsAuctionTeam.builder().id(301L).teamName("Rohan").build();
        SportsAuctionTeam placeholderTeam = SportsAuctionTeam.builder().id(302L).teamName("Quarter Final 2 (Winner)").build();

        SportsTournamentMatch sfMatch = SportsTournamentMatch.builder()
                .id(601L)
                .config(config)
                .round(MatchRound.SEMI_FINAL)
                .matchNumber(5)
                .placeholderTeamA("Quarter Final 1 (Winner)")
                .placeholderTeamB("Quarter Final 2 (Winner)")
                .scheduledAt(LocalDateTime.of(2026, 12, 24, 17, 0))
                .status(MatchStatus.LIVE)
                .scoreTeamA("0")
                .scoreTeamB("0")
                .build();

        when(matchRepo.findById(601L)).thenReturn(Optional.of(sfMatch));
        when(configRepo.findById(21L)).thenReturn(Optional.of(config));
        when(teamRepo.findByConfigIdOrderByTeamName(21L)).thenReturn(List.of(sfWinner, placeholderTeam));
        when(teamRepo.findById(301L)).thenReturn(Optional.of(sfWinner));
        when(teamRepo.findById(302L)).thenReturn(Optional.of(placeholderTeam));
        when(groupRepo.findByConfigIdOrderByGroupOrder(21L)).thenReturn(List.of());
        when(matchRepo.findByConfigId(21L)).thenReturn(List.of(sfMatch));
        when(matchRepo.save(any(SportsTournamentMatch.class))).thenAnswer(inv -> inv.getArgument(0));

        SportsMatchResponse singleSide = schedulerService.updateKnockoutMatchParticipants(
                601L,
                new SportsMatchParticipantsUpdateRequest(301L, null, null, false)
        );
        assertThat(singleSide.teamAId()).isEqualTo(301L);
        assertThat(singleSide.teamAName()).isEqualTo("Rohan");
        assertThat(singleSide.teamBId()).isNull();
        assertThat(singleSide.teamBName()).isEqualTo("Quarter Final 2 (Winner)");

        assertThatThrownBy(() -> schedulerService.updateKnockoutMatchParticipants(
                601L,
                new SportsMatchParticipantsUpdateRequest(null, 302L, null, false)
        )).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("placeholder");
    }

    @Test
    @DisplayName("applyResult allows paper backfill for SF after Final is COMPLETED (opposite slot or preserveDownstream)")
    void testBackfillSemiFinalAfterFinalCompleted() {
        SportsTournamentConfig config = new SportsTournamentConfig();
        config.setId(30L);

        SportsAuctionTeam sfWinnerA = SportsAuctionTeam.builder().id(401L).teamName("Vikram").build();
        SportsAuctionTeam sfLoserB = SportsAuctionTeam.builder().id(402L).teamName("Karthik").build();
        SportsAuctionTeam otherFinalist = SportsAuctionTeam.builder().id(403L).teamName("Arjun").build();

        SportsTournamentMatch sf1 = SportsTournamentMatch.builder()
                .id(701L)
                .config(config)
                .round(MatchRound.SEMI_FINAL)
                .matchNumber(1)
                .teamA(sfWinnerA)
                .teamB(sfLoserB)
                .winnerAdvancesToMatchId(703L)
                .scheduledAt(LocalDateTime.now().minusHours(2))
                .status(MatchStatus.PUBLISHED)
                .build();

        // Final was manually assigned with Vikram on Side B (opposite of SF1 Side A feed) and already COMPLETED
        SportsTournamentMatch finalMatch = SportsTournamentMatch.builder()
                .id(703L)
                .config(config)
                .round(MatchRound.FINAL)
                .matchNumber(3)
                .winnerFeedFromMatchA(701L)
                .teamA(otherFinalist)
                .teamB(sfWinnerA)
                .winner(sfWinnerA)
                .winnerName("Vikram")
                .status(MatchStatus.COMPLETED)
                .scheduledAt(LocalDateTime.now())
                .build();

        when(matchRepo.findById(701L)).thenReturn(Optional.of(sf1));
        when(teamRepo.findById(401L)).thenReturn(Optional.of(sfWinnerA));
        when(teamRepo.findById(402L)).thenReturn(Optional.of(sfLoserB));
        when(matchRepo.findById(703L)).thenReturn(Optional.of(finalMatch));
        when(matchRepo.save(any(SportsTournamentMatch.class))).thenAnswer(inv -> inv.getArgument(0));

        // 1) Even without preserveDownstream, Vikram is already competing in Final -> succeeds without throwing
        bracketGenerator.applyResult(new SportsMatchResultRequest(
                701L, 401L, "21-14,21-12", "14-21,12-21", "Paper scorecard", null, null, null, null, "Vikram", "A"
        ));
        assertThat(sf1.getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(finalMatch.getTeamA()).isEqualTo(otherFinalist);
        assertThat(finalMatch.getTeamB()).isEqualTo(sfWinnerA);

        // 2) Even if a different team won on paper and Final was played with a replacement, preserveDownstream=true preserves Final
        sf1.setStatus(MatchStatus.PUBLISHED);
        bracketGenerator.applyResult(new SportsMatchResultRequest(
                701L, 402L, "19-21", "21-19", "Paper scorecard backfill", null, null, null, null,
                "Karthik", "B", null, null, null, null, Boolean.TRUE
        ));
        assertThat(sf1.getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(sf1.getWinner()).isEqualTo(sfLoserB);
        assertThat(finalMatch.getTeamA()).isEqualTo(otherFinalist);
    }

    @Test
    @DisplayName("getConfigTeams includes groupRank, groupPoints, and groupPlayed for group standings hints")
    void testGetConfigTeamsIncludesGroupStandingsHints() {
        SportsTournamentConfig config = new SportsTournamentConfig();
        config.setId(40L);

        SportsTournamentGroup groupA = new SportsTournamentGroup();
        groupA.setId(1L);
        groupA.setGroupName("Group A");

        SportsAuctionTeam team1 = SportsAuctionTeam.builder().id(501L).teamName("Rising Stars").build();
        SportsAuctionTeam team2 = SportsAuctionTeam.builder().id(502L).teamName("Spikers").build();

        SportsGroupTeamStanding st1 = SportsGroupTeamStanding.builder().team(team1).group(groupA).played(3).points(6).build();
        SportsGroupTeamStanding st2 = SportsGroupTeamStanding.builder().team(team2).group(groupA).played(3).points(4).build();

        when(configRepo.findById(40L)).thenReturn(Optional.of(config));
        when(teamRepo.findByConfigIdOrderByTeamName(40L)).thenReturn(List.of(team1, team2));
        when(groupRepo.findByConfigIdOrderByGroupOrder(40L)).thenReturn(List.of(groupA));
        when(standingRepo.findByGroupIdOrderByPointsDescNetRunRateDesc(1L)).thenReturn(List.of(st1, st2));

        var teams = schedulerService.getConfigTeams(40L);
        var rising = teams.stream().filter(m -> Long.valueOf(501L).equals(m.get("id"))).findFirst().orElseThrow();
        var spikers = teams.stream().filter(m -> Long.valueOf(502L).equals(m.get("id"))).findFirst().orElseThrow();

        assertThat(rising.get("group")).isEqualTo("Group A");
        assertThat(rising.get("groupRank")).isEqualTo(1);
        assertThat(rising.get("groupPoints")).isEqualTo(6);
        assertThat(rising.get("groupPlayed")).isEqualTo(3);

        assertThat(spikers.get("groupRank")).isEqualTo(2);
        assertThat(spikers.get("groupPoints")).isEqualTo(4);
    }
}
