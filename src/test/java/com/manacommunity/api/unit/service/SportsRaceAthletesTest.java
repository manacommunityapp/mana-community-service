package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.sports.dto.SportsRaceAthleteResponse;
import com.manacommunity.api.sports.dto.SportsRaceResultRequest;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.repository.SportsAuctionConfigRepository;
import com.manacommunity.api.sports.repository.SportsAuctionPlayerRepository;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsRaceResultRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.scheduler.SportsRaceResult;
import com.manacommunity.api.sports.scheduler.SportsRaceResultService;
import com.manacommunity.api.sports.scheduler.SportsTournamentConfig;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.user.service.LoggedInUserService.ResolvedUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

/** Who can be given a race time, and saving one for an entrant that has no player record. */
class SportsRaceAthletesTest {

    private static final long MATCH = 9L;
    private static final long EVENT = 4L;

    private final SportsRaceResultRepository results = mock(SportsRaceResultRepository.class);
    private final SportsTournamentMatchRepository matches = mock(SportsTournamentMatchRepository.class);
    private final SportsAuctionPlayerRepository players = mock(SportsAuctionPlayerRepository.class);
    private final SportsAuctionTeamRepository teams = mock(SportsAuctionTeamRepository.class);
    private final SportsAuctionConfigRepository auctions = mock(SportsAuctionConfigRepository.class);
    private final SportsRaceResultService service = new SportsRaceResultService(
            results, matches, players, teams, auctions, new ObjectMapper(), null, null);

    private final Community community = community(1L);
    private final SportsTournamentMatch match = mock(SportsTournamentMatch.class);

    @BeforeEach
    void setUp() {
        SportsEvent event = mock(SportsEvent.class);
        when(event.getId()).thenReturn(EVENT);
        SportsTournamentConfig config = mock(SportsTournamentConfig.class);
        when(config.getEvent()).thenReturn(event);
        when(match.getId()).thenReturn(MATCH);
        when(match.getConfig()).thenReturn(config);
        when(match.getCommunity()).thenReturn(community);
        when(matches.findById(MATCH)).thenReturn(Optional.of(match));
    }

    private static Community community(long id) {
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(id);
        return community;
    }

    private SportsAuctionTeam team(long id, String name) {
        SportsAuctionTeam team = SportsAuctionTeam.builder().teamName(name).community(community).build();
        team.setId(id);
        when(teams.findById(id)).thenReturn(Optional.of(team));
        return team;
    }

    private SportsAuctionPlayer player(long id, String name, SportsAuctionTeam team) {
        SportsAuctionPlayer player = SportsAuctionPlayer.builder()
                .playerName(name).community(community).assignedTeam(team).build();
        player.setId(id);
        when(players.findById(id)).thenReturn(Optional.of(player));
        return player;
    }

    private static SportsRaceResultRequest timeFor(Long playerId, Long teamId) {
        return new SportsRaceResultRequest(MATCH, playerId, teamId, 1, 3, 12_480L, "12.480", "FINISHED", null, null);
    }

    @Test
    @DisplayName("Lists the match's sides first, rosters, lone entrants and confirmed players, without duplicates")
    void listsEveryEntrantOnce() {
        SportsAuctionTeam falcons = team(1, "Falcons");
        SportsAuctionTeam divya = team(2, "Divya");
        SportsAuctionTeam bye = team(3, "BYE");
        when(match.getTeamA()).thenReturn(divya);
        when(match.getTeamB()).thenReturn(bye);
        when(teams.findByEventIdOrderByTeamName(EVENT)).thenReturn(List.of(divya, falcons));
        SportsAuctionConfig auction = mock(SportsAuctionConfig.class);
        when(auction.getId()).thenReturn(8L);
        when(auctions.findByEventId(EVENT)).thenReturn(Optional.of(auction));
        SportsAuctionPlayer runner = player(31, "Asha", falcons);
        SportsAuctionPlayer divyaPlayer = player(32, "divya", null);
        SportsAuctionPlayer farid = player(33, "Farid", null);
        SportsAuctionPlayer gone = player(34, "Gita", null);
        gone.setStatus(SportsAuctionPlayer.PlayerStatus.WITHDRAWN);
        when(players.findByAssignedTeamIdIn(anyCollection())).thenReturn(List.of(runner));
        when(players.findByConfigId(8L)).thenReturn(List.of(runner, divyaPlayer, farid, gone));

        List<SportsRaceAthleteResponse> athletes = service.getAthletes(MATCH, new ResolvedUser(null, false, 1L));

        assertEquals(List.of(
                new SportsRaceAthleteResponse(32L, 2L, "Divya", "Divya"),
                new SportsRaceAthleteResponse(31L, 1L, "Asha", "Falcons"),
                new SportsRaceAthleteResponse(33L, null, "Farid", null)), athletes);
    }

    @Test
    @DisplayName("A scorer from another community cannot read the entrants")
    void entrantsStayInTheirCommunity() {
        assertThrows(AccessDeniedException.class,
                () -> service.getAthletes(MATCH, new ResolvedUser(null, false, 2L)));
    }

    @Test
    @DisplayName("An entrant with no player record gets one when their time is saved")
    void createsThePlayerForALoneEntrant() {
        SportsAuctionTeam divya = team(2, "Divya");
        when(players.findByAssignedTeamIdIn(anyCollection())).thenReturn(List.of());
        when(players.save(any())).thenAnswer(call -> {
            SportsAuctionPlayer saved = call.getArgument(0);
            saved.setId(50L);
            return saved;
        });
        when(results.save(any())).thenAnswer(call -> call.getArgument(0));
        when(results.findById(any())).thenReturn(Optional.empty());

        service.recordResult(timeFor(null, 2L));

        ArgumentCaptor<SportsRaceResult> saved = ArgumentCaptor.forClass(SportsRaceResult.class);
        verify(results).save(saved.capture());
        assertEquals("Divya", saved.getValue().getPlayer().getPlayerName());
        assertEquals(divya, saved.getValue().getPlayer().getAssignedTeam());
        assertEquals(divya, saved.getValue().getTeam());
        assertEquals(12_480L, saved.getValue().getFinishTimeMillis());
    }

    @Test
    @DisplayName("An athlete from another community is refused")
    void refusesAnOutsider() {
        SportsAuctionPlayer outsider = player(60, "Omar", null);
        outsider.setCommunity(community(2L));

        assertThrows(InvalidInputException.class, () -> service.recordResult(timeFor(60L, null)));
        verify(results, never()).save(any());
    }

    @Test
    @DisplayName("A result has to name someone")
    void needsAnAthlete() {
        assertThrows(InvalidInputException.class, () -> service.recordResult(timeFor(null, null)));
    }
}
