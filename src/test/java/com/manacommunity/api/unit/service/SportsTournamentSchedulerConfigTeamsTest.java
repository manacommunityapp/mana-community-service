package com.manacommunity.api.unit.service;

import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.scheduler.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("SportsTournamentSchedulerService.getConfigTeams")
class SportsTournamentSchedulerConfigTeamsTest {

    @Mock private SportsRegistrationValidator registrationValidator;
    @Mock private SportsSeedingService seedingService;
    @Mock private SportsBracketGenerator bracketGenerator;
    @Mock private SportsMatchPersistenceService matchPersistence;
    @Mock private SportsSchedulerNotificationService notificationService;
    @Mock private SportsTournamentResultNotifier resultNotifier;
    @Mock private SportsTournamentConfigRepository configRepo;
    @Mock private SportsTournamentGroupRepository groupRepo;
    @Mock private SportsTournamentMatchRepository matchRepo;
    @Mock private SportsMatchResultRepository matchResultRepo;
    @Mock private SportsGroupTeamStandingRepository standingRepo;
    @Mock private SportsVenueRepository venueRepo;
    @Mock private SportsCourtRepository courtRepo;
    @Mock private SportsAuctionTeamRepository teamRepo;
    @Mock private SportsAuctionConfigRepository auctionConfigRepo;
    @Mock private SportsEventRepository eventRepo;
    @Mock private TournamentStageService stageService;
    @Mock private SportsScheduleVersionRepository versionRepo;
    @Mock private SportsAuctionPlayerRepository playerRepo;

    private SportsTournamentSchedulerService schedulerService;

    @BeforeEach
    void setUp() {
        schedulerService = new SportsTournamentSchedulerService(
                registrationValidator,
                seedingService,
                bracketGenerator,
                matchPersistence,
                notificationService,
                resultNotifier,
                configRepo,
                groupRepo,
                matchRepo,
                matchResultRepo,
                standingRepo,
                venueRepo,
                courtRepo,
                teamRepo,
                auctionConfigRepo,
                eventRepo,
                stageService,
                versionRepo
        );
        ReflectionTestUtils.setField(schedulerService, "playerRepo", playerRepo);
    }

    @Test
    @DisplayName("attaches active rostered players ordered by queueOrder and excludes withdrawn players")
    @SuppressWarnings("unchecked")
    void getConfigTeams_includesActiveRosterPlayersSortedAndFiltersWithdrawn() {
        SportsEvent event = new SportsEvent();
        event.setId(1134L);

        SportsTournamentConfig config = new SportsTournamentConfig();
        config.setId(48L);
        config.setEvent(event);

        SportsAuctionTeam royals = SportsAuctionTeam.builder()
                .id(365L)
                .teamName("Emperia Royals")
                .ownerName("Sandeep Kamarapu")
                .colorHex("#2563eb")
                .build();
        SportsAuctionTeam titans = SportsAuctionTeam.builder()
                .id(366L)
                .teamName("Lakshmi Titans")
                .ownerName("Sunil Kanthala")
                .colorHex("#dc2626")
                .build();

        SportsAuctionPlayer p2 = SportsAuctionPlayer.builder()
                .id(307L)
                .assignedTeam(royals)
                .playerName("Aarav Patel")
                .playerRole("Opening Batsman")
                .category("Batsmen")
                .queueOrder(2)
                .rating(82)
                .status(SportsAuctionPlayer.PlayerStatus.SOLD)
                .build();
        SportsAuctionPlayer p1 = SportsAuctionPlayer.builder()
                .id(306L)
                .assignedTeam(royals)
                .playerName("Sandeep Kamarapu")
                .playerRole("Captain & Fast All-Rounder")
                .category("AllRounders")
                .queueOrder(1)
                .rating(88)
                .status(SportsAuctionPlayer.PlayerStatus.SOLD)
                .build();
        SportsAuctionPlayer withdrawn = SportsAuctionPlayer.builder()
                .id(999L)
                .assignedTeam(royals)
                .playerName("Withdrawn Player")
                .queueOrder(3)
                .status(SportsAuctionPlayer.PlayerStatus.WITHDRAWN)
                .build();

        when(configRepo.findById(48L)).thenReturn(Optional.of(config));
        when(teamRepo.findByConfigIdOrderByTeamName(48L)).thenReturn(List.of(royals, titans));
        when(groupRepo.findByConfigIdOrderByGroupOrder(48L)).thenReturn(List.of());
        when(playerRepo.findByAssignedTeamIdIn(List.of(365L, 366L))).thenReturn(List.of(p2, withdrawn, p1));

        List<Map<String, Object>> result = schedulerService.getConfigTeams(48L);

        assertThat(result).hasSize(2);

        Map<String, Object> royalsMap = result.get(0);
        List<Map<String, Object>> royalsPlayers = (List<Map<String, Object>>) royalsMap.get("players");
        assertThat(royalsPlayers).hasSize(2);
        assertThat(royalsPlayers.get(0).get("playerName")).isEqualTo("Sandeep Kamarapu");
        assertThat(royalsPlayers.get(0).get("id")).isEqualTo(306L);
        assertThat(royalsPlayers.get(0).get("playerRole")).isEqualTo("Captain & Fast All-Rounder");
        assertThat(royalsPlayers.get(1).get("playerName")).isEqualTo("Aarav Patel");

        Map<String, Object> titansMap = result.get(1);
        assertThat((List<Map<String, Object>>) titansMap.get("players")).isEmpty();
    }
}
