package com.manacommunity.api.unit.service;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.service.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.controller.*;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.dto.SportsBulkMatchSaveRequest;

import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.sports.repository.SportsCourtRepository;
import com.manacommunity.api.sports.repository.SportsMetaRepository;
import com.manacommunity.api.sports.repository.SportsEventRepository;
import com.manacommunity.api.sports.repository.SportsVenueRepository;
import com.manacommunity.api.sports.scheduler.SportsMatchPersistenceService;
import com.manacommunity.api.sports.scheduler.SportsTimeSlotAllocator;
import com.manacommunity.api.support.TestDataBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("SportsMatchPersistenceService - saveMatchesBulk")
class SportsMatchPersistenceServiceTest {

    @Mock SportsTournamentConfigRepository  configRepo;
    @Mock SportsTournamentGroupRepository   groupRepo;
    @Mock SportsTournamentMatchRepository   matchRepo;
    @Mock SportsGroupTeamStandingRepository standingRepo;
    @Mock SportsAuctionTeamRepository       teamRepo;
    @Mock AppUserRepository           userRepo;
    @Mock SportsMetaRepository         sportMetaRepo;
    @Mock CommunityRepository         communityRepo;
    @Mock SportsEventRepository       eventRepo;
    @Mock SportsVenueRepository             venueRepo;
    @Mock SportsCourtRepository             courtRepo;
    @Mock SportsTimeSlotAllocator           timeSlots;
    @Mock com.manacommunity.api.sports.service.SportsEventPhaseService phaseService;

    @InjectMocks SportsMatchPersistenceService service;

    private SportsTournamentConfig config() {
        return TestDataBuilder.tournamentConfig(84L);
    }

    private SportsBulkMatchSaveRequest.MatchData matchData(String stage, String homeName, String awayName) {
        return new SportsBulkMatchSaveRequest.MatchData(
                10L, 84L, "Group A", stage,
                1, homeName, "1",
                awayName, "2",
                LocalDate.now().plusDays(7).toString(), "10:00",
                90, null, null, "SCHEDULED"
        );
    }

    @Nested
    @DisplayName("saveMatchesBulk")
    class SaveBulk {

        @Test
        @DisplayName("deletes existing matches and saves new ones")
        void deletesAndSaves() {
            SportsTournamentConfig config = config();
            when(configRepo.findById(84L)).thenReturn(Optional.of(config));
            when(teamRepo.findById(1L)).thenReturn(Optional.empty());
            when(teamRepo.findById(2L)).thenReturn(Optional.empty());

            List<SportsBulkMatchSaveRequest.MatchData> matches = List.of(
                    matchData("GROUP", "Team A", "Team B"),
                    matchData("GROUP", "Team C", "Team D")
            );

            int saved = service.saveMatchesBulk(84L, matches);

            assertThat(saved).isEqualTo(2);
            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<SportsTournamentMatch>> captor = ArgumentCaptor.forClass(List.class);
            verify(matchRepo).saveAll(captor.capture());
            assertThat(captor.getValue()).hasSize(2);
        }

        @Test
        @DisplayName("GROUP stage maps to GROUP_STAGE round")
        void groupStageRound() {
            when(configRepo.findById(84L)).thenReturn(Optional.of(config()));
            when(teamRepo.findById(anyLong())).thenReturn(Optional.empty());

            service.saveMatchesBulk(84L, List.of(matchData("GROUP", "A", "B")));

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<SportsTournamentMatch>> captor = ArgumentCaptor.forClass(List.class);
            verify(matchRepo).saveAll(captor.capture());
            assertThat(captor.getValue().get(0).getRound()).isEqualTo(MatchRound.GROUP_STAGE);
        }

        @Test
        @DisplayName("PLAYOFF stage maps to SEMI_FINAL round")
        void playoffRound() {
            when(configRepo.findById(84L)).thenReturn(Optional.of(config()));
            when(teamRepo.findById(anyLong())).thenReturn(Optional.empty());

            service.saveMatchesBulk(84L, List.of(matchData("PLAYOFF", "A", "B")));

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<SportsTournamentMatch>> captor = ArgumentCaptor.forClass(List.class);
            verify(matchRepo).saveAll(captor.capture());
            assertThat(captor.getValue().get(0).getRound()).isEqualTo(MatchRound.SEMI_FINAL);
        }

        @Test
        @DisplayName("KNOCKOUT stage maps to QUARTER_FINAL round")
        void knockoutRound() {
            when(configRepo.findById(84L)).thenReturn(Optional.of(config()));
            when(teamRepo.findById(anyLong())).thenReturn(Optional.empty());

            service.saveMatchesBulk(84L, List.of(matchData("KNOCKOUT", "A", "B")));

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<SportsTournamentMatch>> captor = ArgumentCaptor.forClass(List.class);
            verify(matchRepo).saveAll(captor.capture());
            assertThat(captor.getValue().get(0).getRound()).isEqualTo(MatchRound.QUARTER_FINAL);
        }

        @Test
        @DisplayName("TBD team ID does not trigger a DB lookup")
        void tbdTeamNotLookedUp() {
            when(configRepo.findById(84L)).thenReturn(Optional.of(config()));

            SportsBulkMatchSaveRequest.MatchData m = new SportsBulkMatchSaveRequest.MatchData(
                    10L, 84L, "Playoffs", "KNOCKOUT", 1,
                    "Winner A", "TBD", "Winner B", "TBD",
                    LocalDate.now().toString(), "12:00", 60, null, null, "SCHEDULED");

            service.saveMatchesBulk(84L, List.of(m));

            verify(teamRepo, never()).findById(anyLong());
        }

        @Test
        @DisplayName("throws ResourceNotFoundException for unknown configId")
        void unknownConfig() {
            when(configRepo.findById(anyLong())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.saveMatchesBulk(999L, List.of()))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("999");
        }


        @Test
        @DisplayName("match notes contain team names as JSON")
        void matchNotesContainTeamNames() {
            when(configRepo.findById(84L)).thenReturn(Optional.of(config()));
            when(teamRepo.findById(anyLong())).thenReturn(Optional.empty());

            service.saveMatchesBulk(84L, List.of(matchData("GROUP", "Alpha FC", "Beta SC")));

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<SportsTournamentMatch>> captor = ArgumentCaptor.forClass(List.class);
            verify(matchRepo).saveAll(captor.capture());
            String notes = captor.getValue().get(0).getMatchNotes();
            assertThat(notes).contains("Alpha FC").contains("Beta SC");
        }
    }
}
