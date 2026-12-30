package com.manacommunity.api.sports;

import com.manacommunity.api.dto.BidRequest;
import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.dto.AssignPlayerRequest;
import com.manacommunity.api.sports.dto.SportsAuctionPlayerResponse;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.service.SportsAuctionWebSocketService;
import com.manacommunity.api.sports.service.impl.SportsAuctionServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pilot rule checks for #17 Cricket auction:
 * - 58-player pool across 8 teams with squadLimit=7 leaves 2 RESERVE_POOL players
 * - RESERVE_POOL players stay in standby instead of being re-queued into bidding
 * - Organizers / confirmed captains can place bids on behalf of an ownerless team
 */
class CricketPilotAuctionRulesTest {

    private final SportsAuctionConfigRepository configRepo = mock(SportsAuctionConfigRepository.class);
    private final SportsAuctionPlayerRepository playerRepo = mock(SportsAuctionPlayerRepository.class);
    private final SportsAuctionBidRepository bidRepo = mock(SportsAuctionBidRepository.class);
    private final SportsAuctionTeamRepository teamRepo = mock(SportsAuctionTeamRepository.class);
    private final SportsAuctionSessionLogRepository logRepo = mock(SportsAuctionSessionLogRepository.class);
    private final SportsMetaRepository sportRepo = mock(SportsMetaRepository.class);
    private final AppUserRepository userRepo = mock(AppUserRepository.class);
    private final SportsAuctionConfigCategoryRepository categoryRepo = mock(SportsAuctionConfigCategoryRepository.class);
    private final SportsAuctionDisputeCommitteeRepository committeeRepo = mock(SportsAuctionDisputeCommitteeRepository.class);
    private final SportsEventRegistrationRepository registrationRepo = mock(SportsEventRegistrationRepository.class);
    private final SportsEventRepository eventRepo = mock(SportsEventRepository.class);
    private final AuditService auditService = mock(AuditService.class);
    private final NotificationManagementService notificationService = mock(NotificationManagementService.class);
    private final SportsAuctionWebSocketService auctionWs = mock(SportsAuctionWebSocketService.class);

    private SportsAuctionServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new SportsAuctionServiceImpl(
                configRepo, playerRepo, bidRepo, teamRepo, logRepo, sportRepo, userRepo,
                categoryRepo, committeeRepo, registrationRepo, eventRepo, auditService,
                new SimpleMeterRegistry(), notificationService, auctionWs);
        when(playerRepo.save(any(SportsAuctionPlayer.class))).thenAnswer(inv -> inv.getArgument(0));
        when(teamRepo.save(any(SportsAuctionTeam.class))).thenAnswer(inv -> inv.getArgument(0));
        when(bidRepo.save(any(SportsAuctionBid.class))).thenAnswer(inv -> {
            SportsAuctionBid b = inv.getArgument(0);
            b.setId(901L);
            return b;
        });
        when(userRepo.getReferenceById(any())).thenAnswer(inv -> AppUser.builder().id(inv.getArgument(0)).build());
    }

    @Test
    @DisplayName("58 players across 8 teams with squadLimit=7 keeps 2 PASSED players in RESERVE_POOL and allows replacement assignment up to ceil(58/8)=8")
    void reservePoolAndReplacementAssignment() {
        Community comm = new Community();
        comm.setId(1L);
        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(10L)
                .community(comm)
                .seasonName("Pilot Cricket 58")
                .totalTeams(8)
                .totalPlayers(58)
                .squadLimit(7)
                .basePrice(500)
                .budgetPerTeam(20000L)
                .bidIncrementDefault(100)
                .bidIncrementThreshold(2000L)
                .bidIncrementAbove(200)
                .unsoldRule(SportsAuctionConfig.UnsoldRule.RESERVE_POOL)
                .status(SportsAuctionConfig.AuctionStatus.LIVE)
                .build();

        SportsAuctionPlayer reservePlayer = SportsAuctionPlayer.builder()
                .id(57L)
                .config(config)
                .playerName("Reserve All-Rounder")
                .category("ALL_ROUNDER")
                .basePrice(500)
                .status(SportsAuctionPlayer.PlayerStatus.PASSED)
                .build();

        SportsAuctionTeam targetTeam = SportsAuctionTeam.builder()
                .id(3L)
                .config(config)
                .community(comm)
                .teamName("Falcons")
                .captainNomination(true)
                .captainConfirmation(true)
                .totalBudget(20000L)
                .remainingBudget(15000L)
                .spent(5000L)
                .reservedBudget(0L)
                .build();

        when(configRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(config));
        assertThatThrownBy(() -> service.requeueUnsoldPlayers(10L, 100L))
                .isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("RESERVE_POOL");

        when(playerRepo.findByConfigIdAndStatusOrderByQueueOrderAsc(10L, SportsAuctionPlayer.PlayerStatus.PASSED))
                .thenReturn(List.of(reservePlayer));
        List<SportsAuctionPlayerResponse> reserveList = service.getReservePool(10L);
        assertThat(reserveList).hasSize(1);
        assertThat(reserveList.get(0).getPlayerName()).isEqualTo("Reserve All-Rounder");

        // All 8 teams reached squadLimit=7 (8x7=56); reserve replacement takes Falcons to maxSquadSize=8
        SportsAuctionTeam otherTeam = SportsAuctionTeam.builder()
                .id(4L).config(config).captainNomination(true).captainConfirmation(true)
                .totalBudget(20000L).remainingBudget(15000L).spent(5000L).reservedBudget(0L).build();
        when(playerRepo.findById(57L)).thenReturn(Optional.of(reservePlayer));
        when(playerRepo.findByIdForUpdate(57L)).thenReturn(Optional.of(reservePlayer));
        when(teamRepo.findByIdForUpdate(3L)).thenReturn(Optional.of(targetTeam));
        when(teamRepo.findByConfigIdOrderByTeamName(10L)).thenReturn(List.of(targetTeam, otherTeam));
        when(playerRepo.countByAssignedTeamIdAndStatusIn(eq(3L), any())).thenReturn(7L);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(eq(4L), any())).thenReturn(7L);
        when(bidRepo.findTopBidsForPlayer(eq(57L), any())).thenReturn(List.of());

        SportsAuctionPlayer assigned = service.assignPlayer(new AssignPlayerRequest(57L, 3L, 500L), 100L);
        assertThat(assigned.getStatus()).isEqualTo(SportsAuctionPlayer.PlayerStatus.SOLD);
        assertThat(assigned.getAssignedTeam().getId()).isEqualTo(3L);
        assertThat(assigned.getSoldPrice()).isEqualTo(500L);
    }

    @Test
    @DisplayName("Organizer floor desk can place valid bids on behalf of an ownerless team")
    void ownerlessTeamControlledByAuctionDesk() {
        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(11L)
                .totalTeams(8)
                .totalPlayers(58)
                .squadLimit(7)
                .basePrice(500)
                .budgetPerTeam(20000L)
                .bidIncrementDefault(100)
                .bidIncrementThreshold(2000L)
                .bidIncrementAbove(200)
                .unsoldRule(SportsAuctionConfig.UnsoldRule.RESERVE_POOL)
                .status(SportsAuctionConfig.AuctionStatus.LIVE)
                .build();

        SportsAuctionPlayer blockPlayer = SportsAuctionPlayer.builder()
                .id(101L)
                .config(config)
                .playerName("Opening Batter")
                .basePrice(500)
                .status(SportsAuctionPlayer.PlayerStatus.QUEUED)
                .build();

        // Ownerless team (ownerUser == null) with confirmed captain slot on floor
        SportsAuctionTeam ownerlessTeam = SportsAuctionTeam.builder()
                .id(20L)
                .config(config)
                .teamName("Guardians (Desk-Operated)")
                .ownerUser(null)
                .captainNomination(true)
                .captainConfirmation(true)
                .totalBudget(20000L)
                .remainingBudget(20000L)
                .spent(0L)
                .reservedBudget(0L)
                .build();

        when(configRepo.findByIdForUpdate(11L)).thenReturn(Optional.of(config));
        when(playerRepo.findByIdForUpdate(101L)).thenReturn(Optional.of(blockPlayer));
        when(bidRepo.findTopBidsForPlayer(eq(101L), any())).thenReturn(List.of());
        when(bidRepo.findMaxBidForPlayer(101L)).thenReturn(Optional.empty());
        when(teamRepo.findByIdForUpdate(20L)).thenReturn(Optional.of(ownerlessTeam));
        when(teamRepo.findByConfigIdOrderByTeamName(11L)).thenReturn(List.of(ownerlessTeam));
        when(playerRepo.countByAssignedTeamIdAndStatusIn(eq(20L), any())).thenReturn(0L);

        SportsAuctionBid bid = service.placeBid(new BidRequest(11L, 101L, 20L, 500L, false), 100L);
        assertThat(bid.getId()).isEqualTo(901L);
        assertThat(bid.getBidAmount()).isEqualTo(500L);
        assertThat(ownerlessTeam.getReservedBudget()).isEqualTo(500L);
    }
}
