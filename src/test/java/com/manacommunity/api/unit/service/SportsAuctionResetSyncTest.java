package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.dto.SportsAuctionConfigRequest;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.service.SportsAuctionWebSocketService;
import com.manacommunity.api.sports.service.impl.SportsAuctionServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("SportsAuctionServiceImpl.resetAuction registration sync")
class SportsAuctionResetSyncTest {

    @Mock private SportsAuctionConfigRepository configRepo;
    @Mock private SportsAuctionPlayerRepository playerRepo;
    @Mock private SportsAuctionBidRepository bidRepo;
    @Mock private SportsAuctionTeamRepository teamRepo;
    @Mock private SportsAuctionSessionLogRepository logRepo;
    @Mock private SportsMetaRepository sportRepo;
    @Mock private AppUserRepository userRepo;
    @Mock private SportsAuctionConfigCategoryRepository auctionConfigCategoryRepo;
    @Mock private SportsAuctionDisputeCommitteeRepository committeeRepo;
    @Mock private SportsEventRegistrationRepository registrationRepo;
    @Mock private SportsEventRepository eventRepo;
    @Mock private AuditService auditService;
    @Mock private SimpleMeterRegistry meterRegistry;
    @Mock private NotificationManagementService notificationService;
    @Mock private SportsAuctionWebSocketService auctionWs;

    @InjectMocks
    private SportsAuctionServiceImpl auctionService;

    @Test
    @DisplayName("adds only the confirmed registrations missing from the pool, with the sport's category")
    void reset_addsMissingConfirmedRegistrations() {
        SportsEvent event = SportsEvent.builder().id(10L).build();
        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(2L).event(event).sport(SportsMeta.builder().name("Volleyball").build())
                .status(SportsAuctionConfig.AuctionStatus.DRAFT).basePrice(1000).totalPlayers(1).build();
        AppUser inPool = AppUser.builder().id(1L).build();
        AppUser missing = AppUser.builder().id(2L).build();

        when(configRepo.findByIdForUpdate(2L)).thenReturn(Optional.of(config));
        when(registrationRepo.findByEventIdAndStatus(10L, SportsEventRegistration.RegistrationStatus.CONFIRMED))
                .thenReturn(List.of(
                        SportsEventRegistration.builder().user(inPool).playerName("Asha").build(),
                        SportsEventRegistration.builder().user(missing).playerName("Ravi").build()));
        SportsAuctionPlayer asha = SportsAuctionPlayer.builder().id(5L).user(inPool).playerName("Asha").build();
        when(playerRepo.findByConfigId(2L)).thenReturn(List.of(asha));
        when(playerRepo.findAllByConfigIdForUpdate(2L))
                .thenReturn(List.of(asha, SportsAuctionPlayer.builder().id(6L).playerName("Ravi").build()));
        when(auctionConfigCategoryRepo.findByConfigId(2L))
                .thenReturn(List.of(new SportsAuctionConfigCategory(config, "Setters")));
        when(teamRepo.findByConfigIdOrderByTeamName(2L)).thenReturn(List.of());

        var result = auctionService.resetAuction(2L, 99L);

        ArgumentCaptor<SportsAuctionPlayer> added = ArgumentCaptor.forClass(SportsAuctionPlayer.class);
        verify(playerRepo).save(added.capture());
        assertThat(added.getValue().getPlayerName()).isEqualTo("Ravi");
        assertThat(added.getValue().getCategory()).isEqualTo("Setters");
        assertThat(result.get("playersAdded")).isEqualTo(1);
        assertThat(config.getTotalPlayers()).isEqualTo(2);
    }

    @Test
    @DisplayName("createConfig syncs confirmed registrations from the linked event into the pool")
    void createConfig_syncsExistingConfirmedRegistrations() {
        SportsMeta sport = SportsMeta.builder().id(1L).name("Cricket").build();
        SportsEvent event = SportsEvent.builder().id(10L).sport(sport).build();
        AppUser admin = AppUser.builder().id(99L).build();
        AppUser regUser = AppUser.builder().id(7L).fullName("Vikram").build();

        when(sportRepo.findById(1L)).thenReturn(Optional.of(sport));
        when(eventRepo.findById(10L)).thenReturn(Optional.of(event));
        when(userRepo.findById(99L)).thenReturn(Optional.of(admin));
        when(configRepo.save(any(SportsAuctionConfig.class))).thenAnswer(inv -> {
            SportsAuctionConfig c = inv.getArgument(0);
            if (c.getId() == null) c.setId(3L);
            return c;
        });
        when(registrationRepo.findByEventIdAndStatus(10L, SportsEventRegistration.RegistrationStatus.CONFIRMED))
                .thenReturn(List.of(SportsEventRegistration.builder().user(regUser).playerName("Vikram").role("Bowler").build()));
        when(playerRepo.findByConfigId(3L)).thenReturn(List.of());
        when(playerRepo.countByConfigId(3L)).thenReturn(1L);
        when(teamRepo.findByConfigIdOrderByTeamName(3L)).thenReturn(List.of());

        SportsAuctionConfigRequest req = new SportsAuctionConfigRequest(
                1L, 10L, "Season 1", "OPEN_AUCTION",
                2, 1, 100000L, 1000, 500, 10000L, 1000, 30,
                false, "ROTATION_AUCTION", List.of("Batsmen", "Bowler"), List.of(), 0);

        SportsAuctionConfig saved = auctionService.createConfig(req, 99L);

        assertThat(saved.getId()).isEqualTo(3L);
        ArgumentCaptor<SportsAuctionPlayer> added = ArgumentCaptor.forClass(SportsAuctionPlayer.class);
        verify(playerRepo).save(added.capture());
        assertThat(added.getValue().getPlayerName()).isEqualTo("Vikram");
        assertThat(added.getValue().getCategory()).isEqualTo("Bowler");
    }

    @Test
    @DisplayName("updateConfig syncs confirmed registrations when linking an event")
    void updateConfig_syncsConfirmedRegistrationsWhenEventLinked() {
        SportsMeta sport = SportsMeta.builder().id(1L).name("Cricket").build();
        SportsEvent event = SportsEvent.builder().id(10L).sport(sport).build();
        SportsAuctionConfig existing = SportsAuctionConfig.builder()
                .id(3L).sport(sport).status(SportsAuctionConfig.AuctionStatus.DRAFT)
                .basePrice(1000).totalTeams(2).totalPlayers(1).build();
        AppUser regUser = AppUser.builder().id(7L).fullName("Suresh").build();

        when(configRepo.findById(3L)).thenReturn(Optional.of(existing));
        when(eventRepo.findById(10L)).thenReturn(Optional.of(event));
        when(configRepo.save(any(SportsAuctionConfig.class))).thenAnswer(inv -> inv.getArgument(0));
        when(registrationRepo.findByEventIdAndStatus(10L, SportsEventRegistration.RegistrationStatus.CONFIRMED))
                .thenReturn(List.of(SportsEventRegistration.builder().user(regUser).playerName("Suresh").build()));
        when(playerRepo.findByConfigId(3L)).thenReturn(List.of());
        when(playerRepo.countByConfigId(3L)).thenReturn(1L);
        when(teamRepo.findByConfigIdOrderByTeamName(3L)).thenReturn(List.of());

        SportsAuctionConfigRequest req = new SportsAuctionConfigRequest(
                1L, 10L, "Season 1", "OPEN_AUCTION",
                2, 1, 100000L, 1000, 500, 10000L, 1000, 30,
                false, "ROTATION_AUCTION", null, null, 0);

        auctionService.updateConfig(3L, req);

        ArgumentCaptor<SportsAuctionPlayer> added = ArgumentCaptor.forClass(SportsAuctionPlayer.class);
        verify(playerRepo).save(added.capture());
        assertThat(added.getValue().getPlayerName()).isEqualTo("Suresh");
    }

    @Test
    @DisplayName("updateStatus backfills empty pool from confirmed event registrations before starting")
    void updateStatus_backfillsEmptyPoolFromConfirmedRegistrations() {
        SportsEvent event = SportsEvent.builder().id(10L).build();
        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(3L).event(event).seasonName("Season 1")
                .status(SportsAuctionConfig.AuctionStatus.DRAFT).basePrice(1000).totalPlayers(0).build();
        AppUser regUser = AppUser.builder().id(7L).fullName("Kiran").build();

        when(configRepo.findByIdForUpdate(3L)).thenReturn(Optional.of(config));
        when(teamRepo.countByConfigId(3L)).thenReturn(2L);
        when(playerRepo.countByConfigId(3L)).thenReturn(0L, 1L);
        when(registrationRepo.findByEventIdAndStatus(10L, SportsEventRegistration.RegistrationStatus.CONFIRMED))
                .thenReturn(List.of(SportsEventRegistration.builder().user(regUser).playerName("Kiran").build()));
        when(playerRepo.findByConfigId(3L)).thenReturn(List.of());
        when(teamRepo.findByConfigIdOrderByTeamName(3L)).thenReturn(List.of());
        when(configRepo.save(any(SportsAuctionConfig.class))).thenAnswer(inv -> inv.getArgument(0));

        SportsAuctionConfig updated = auctionService.updateStatus(3L, "ACTIVE");

        assertThat(updated.getStatus()).isEqualTo(SportsAuctionConfig.AuctionStatus.ACTIVE);
        assertThat(updated.getTotalPlayers()).isEqualTo(1);
        verify(playerRepo).save(any(SportsAuctionPlayer.class));
    }

    @Test
    @DisplayName("updateStatus still throws when no players exist and no confirmed registrations can be synced")
    void updateStatus_throwsWhenPoolRemainsEmpty() {
        SportsEvent event = SportsEvent.builder().id(10L).build();
        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(3L).event(event).status(SportsAuctionConfig.AuctionStatus.DRAFT).basePrice(1000).build();

        when(configRepo.findByIdForUpdate(3L)).thenReturn(Optional.of(config));
        when(teamRepo.countByConfigId(3L)).thenReturn(2L);
        when(playerRepo.countByConfigId(3L)).thenReturn(0L);
        when(registrationRepo.findByEventIdAndStatus(10L, SportsEventRegistration.RegistrationStatus.CONFIRMED))
                .thenReturn(List.of());

        assertThatThrownBy(() -> auctionService.updateStatus(3L, "ACTIVE"))
                .isInstanceOf(AuctionStateException.class)
                .hasMessage("Cannot start auction: Player pool is empty.");
    }
}
