package com.manacommunity.api.unit.service;

import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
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
}
