package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.dto.SportsAuctionPlayerRequest;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.service.SportsAuctionWebSocketService;
import com.manacommunity.api.sports.service.impl.SportsAuctionServiceImpl;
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
import static org.mockito.Mockito.*;

/**
 * Add Player used to only ever build cricket stats (matches/runs/wickets/...),
 * so a non-cricket player always ended up with an empty "{}" statsJson no matter
 * what the sport actually needed. Now a generic "notes" field is accepted for
 * sports that don't use cricket stats.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("SportsAuctionServiceImpl.createPlayer")
class SportsAuctionCreatePlayerTest {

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
    @DisplayName("stores a free-text notes field for non-cricket players instead of an empty stats blob")
    void createPlayer_withNotes_storesThemInStatsJson() {
        SportsAuctionConfig config = SportsAuctionConfig.builder().id(2L).build();
        when(configRepo.findById(2L)).thenReturn(Optional.of(config));
        when(playerRepo.findByConfigIdAndCategoryOrderByQueueOrder(2L, "Attackers / Spikers"))
                .thenReturn(List.of());
        when(playerRepo.save(any(SportsAuctionPlayer.class))).thenAnswer(inv -> inv.getArgument(0));

        SportsAuctionPlayerRequest req = new SportsAuctionPlayerRequest();
        req.setPlayerName("Lakshmi P.");
        req.setCategory("Attackers / Spikers");
        req.setBasePrice(1000);
        req.setNotes("Spikes: 45, Blocks: 12");

        SportsAuctionPlayer created = auctionService.createPlayer(2L, req);

        ArgumentCaptor<SportsAuctionPlayer> captor = ArgumentCaptor.forClass(SportsAuctionPlayer.class);
        verify(playerRepo).save(captor.capture());
        assertThat(captor.getValue().getStatsJson()).contains("\"notes\":\"Spikes: 45, Blocks: 12\"");
        assertThat(created.getCategory()).isEqualTo("Attackers / Spikers");
    }

    @Test
    @DisplayName("falls back to an empty stats object when neither cricket fields nor notes are given")
    void createPlayer_withNoStats_storesEmptyObject() {
        SportsAuctionConfig config = SportsAuctionConfig.builder().id(2L).build();
        when(configRepo.findById(2L)).thenReturn(Optional.of(config));
        when(playerRepo.findByConfigIdAndCategoryOrderByQueueOrder(2L, "Setters"))
                .thenReturn(List.of());
        when(playerRepo.save(any(SportsAuctionPlayer.class))).thenAnswer(inv -> inv.getArgument(0));

        SportsAuctionPlayerRequest req = new SportsAuctionPlayerRequest();
        req.setPlayerName("Ravi K.");
        req.setCategory("Setters");
        req.setBasePrice(1000);

        ArgumentCaptor<SportsAuctionPlayer> captor = ArgumentCaptor.forClass(SportsAuctionPlayer.class);
        auctionService.createPlayer(2L, req);
        verify(playerRepo).save(captor.capture());
        assertThat(captor.getValue().getStatsJson()).isEqualTo("{}");
    }

    @Test
    @DisplayName("deletePlayer removes a QUEUED player from the pool")
    void deletePlayer_whenQueued_deletesIt() {
        SportsAuctionPlayer player = SportsAuctionPlayer.builder()
                .id(3L).playerName("Manohara Reddy").status(SportsAuctionPlayer.PlayerStatus.QUEUED).build();
        when(playerRepo.findById(3L)).thenReturn(Optional.of(player));

        auctionService.deletePlayer(3L);

        verify(playerRepo).delete(player);
    }

    @Test
    @DisplayName("deletePlayer refuses to remove a player that has already been sold")
    void deletePlayer_whenSold_throws() {
        SportsAuctionPlayer player = SportsAuctionPlayer.builder()
                .id(3L).playerName("Manohara Reddy").status(SportsAuctionPlayer.PlayerStatus.SOLD).build();
        when(playerRepo.findById(3L)).thenReturn(Optional.of(player));

        assertThatThrownBy(() -> auctionService.deletePlayer(3L))
                .isInstanceOf(AuctionStateException.class);
        verify(playerRepo, never()).delete(any());
    }
}
