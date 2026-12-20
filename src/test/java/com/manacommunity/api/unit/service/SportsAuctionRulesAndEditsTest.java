package com.manacommunity.api.unit.service;

import com.manacommunity.api.dto.BidRequest;
import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.dto.EditLastBidRequest;
import com.manacommunity.api.sports.dto.SoldPlayerRequest;
import com.manacommunity.api.sports.dto.SportsAuctionConfigResponse;
import com.manacommunity.api.sports.dto.SportsAuctionStatsResponse;
import com.manacommunity.api.sports.dto.SportsAuctionTeamResponse;
import com.manacommunity.api.sports.dto.UpdateSoldPlayerRequest;
import com.manacommunity.api.sports.model.SportsAuctionBid;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionPlayer.PlayerStatus;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.service.SportsAuctionWebSocketService;
import com.manacommunity.api.sports.service.impl.SportsAuctionServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Auction last-player checks, config numbers, and bid/sale edits")
class SportsAuctionRulesAndEditsTest {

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
    @Spy private SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    @Mock private NotificationManagementService notificationService;
    @Mock private SportsAuctionWebSocketService auctionWs;

    @InjectMocks
    private SportsAuctionServiceImpl service;

    private SportsAuctionConfig config;
    private SportsAuctionTeam alpha;
    private SportsAuctionTeam beta;
    private SportsAuctionPlayer p1;
    private AppUser admin;

    @BeforeEach
    void setUp() {
        config = SportsAuctionConfig.builder()
                .id(1L)
                .seasonName("Season 1")
                .auctionFormat(SportsAuctionConfig.AuctionFormat.OPEN_AUCTION)
                .status(SportsAuctionConfig.AuctionStatus.LIVE)
                .totalTeams(2)
                .totalPlayers(6)
                .squadLimit(3)
                .budgetPerTeam(5000L)
                .basePrice(1000)
                .bidIncrementDefault(500)
                .bidIncrementThreshold(10000L)
                .bidIncrementAbove(1000)
                .bidTimerSeconds(30)
                .rtmEnabled(true)
                .unsoldRule(SportsAuctionConfig.UnsoldRule.ROTATION_AUCTION)
                .build();

        alpha = SportsAuctionTeam.builder()
                .id(10L).config(config).teamName("Alpha")
                .totalBudget(5000L).remainingBudget(5000L).reservedBudget(0L).spent(0L)
                .rtmCardsRemaining(2).captainNomination(true).captainConfirmation(true).build();
        beta = SportsAuctionTeam.builder()
                .id(20L).config(config).teamName("Beta")
                .totalBudget(5000L).remainingBudget(5000L).reservedBudget(0L).spent(0L)
                .rtmCardsRemaining(2).captainNomination(true).captainConfirmation(true).build();
        p1 = SportsAuctionPlayer.builder()
                .id(100L).config(config).playerName("Virat").category("Batsmen")
                .basePrice(1000).queueOrder(1).status(PlayerStatus.SELLING).build();
        admin = AppUser.builder().id(99L).fullName("Admin").build();

        when(configRepo.findById(1L)).thenReturn(Optional.of(config));
        when(configRepo.findByIdForUpdate(1L)).thenReturn(Optional.of(config));
        when(teamRepo.findByConfigIdOrderByTeamName(1L)).thenReturn(List.of(alpha, beta));
        when(teamRepo.findByConfigIdWithPlayers(1L)).thenReturn(List.of(alpha, beta));
        when(teamRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(alpha));
        when(teamRepo.findByIdForUpdate(20L)).thenReturn(Optional.of(beta));
        when(playerRepo.findById(100L)).thenReturn(Optional.of(p1));
        when(playerRepo.findByIdForUpdate(100L)).thenReturn(Optional.of(p1));
        when(playerRepo.save(any(SportsAuctionPlayer.class))).thenAnswer(inv -> inv.getArgument(0));
        when(teamRepo.save(any(SportsAuctionTeam.class))).thenAnswer(inv -> inv.getArgument(0));
        when(bidRepo.save(any(SportsAuctionBid.class))).thenAnswer(inv -> {
            SportsAuctionBid b = inv.getArgument(0);
            if (b.getId() == null) b.setId(500L);
            return b;
        });
        when(userRepo.getReferenceById(99L)).thenReturn(admin);
    }

    @Test
    @DisplayName("placeBid reserves minimum purse for remaining mandatory slots and allows full budget on the last slot")
    void enforcesPurseReserveUntilLastMandatorySlot() {
        List<PlayerStatus> owned = List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(10L, owned)).thenReturn(0L);
        when(bidRepo.findTopBidsForPlayer(100L, PageRequest.of(0, 1))).thenReturn(List.of());
        when(bidRepo.findMaxBidForPlayer(100L)).thenReturn(Optional.empty());

        // With 0/3 players and ₹5000, must keep ₹2000 for remaining 2 slots -> max bid is ₹3000
        assertThatThrownBy(() -> service.placeBid(new BidRequest(1L, 100L, 10L, 3500L, false), 99L))
                .isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("reserve")
                .hasMessageContaining("₹2000")
                .hasMessageContaining("₹3000");

        // Bidding exact max allowed (₹3000) succeeds
        SportsAuctionBid bid = service.placeBid(new BidRequest(1L, 100L, 10L, 3000L, false), 99L);
        assertThat(bid.getBidAmount()).isEqualTo(3000L);
        assertThat(alpha.getReservedBudget()).isEqualTo(3000L);

        // On the team's LAST required player (2/3 acquired, ₹1000 left), reserve is ₹0 -> can spend full ₹1000
        alpha.setRemainingBudget(1000L);
        alpha.setReservedBudget(0L);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(10L, owned)).thenReturn(2L);
        SportsAuctionBid lastBid = service.placeBid(new BidRequest(1L, 100L, 10L, 1000L, false), 99L);
        assertThat(lastBid.getBidAmount()).isEqualTo(1000L);
    }

    @Test
    @DisplayName("stale config.totalPlayers does not block buying the last player when actual pool is larger")
    void allowsBuyingLastPlayerWhenPoolGrewBeyondConfiguredTotalPlayers() {
        config.setTotalTeams(2);
        config.setTotalPlayers(4); // stale: implied max 2 per team
        config.setSquadLimit(null);
        alpha.setRemainingBudget(1500L);

        List<SportsAuctionPlayer> fivePlayers = List.of(
                p1,
                SportsAuctionPlayer.builder().id(101L).config(config).playerName("P2").status(PlayerStatus.SOLD).build(),
                SportsAuctionPlayer.builder().id(102L).config(config).playerName("P3").status(PlayerStatus.SOLD).build(),
                SportsAuctionPlayer.builder().id(103L).config(config).playerName("P4").status(PlayerStatus.SOLD).build(),
                SportsAuctionPlayer.builder().id(104L).config(config).playerName("P5").status(PlayerStatus.SOLD).build()
        );
        when(playerRepo.findByConfigId(1L)).thenReturn(fivePlayers);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(10L, List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED)))
                .thenReturn(2L);
        when(bidRepo.findTopBidsForPlayer(100L, PageRequest.of(0, 1))).thenReturn(List.of());
        when(bidRepo.findMaxBidForPlayer(100L)).thenReturn(Optional.empty());

        SportsAuctionBid bid = service.placeBid(new BidRequest(1L, 100L, 10L, 1000L, false), 99L);
        assertThat(bid.getBidAmount()).isEqualTo(1000L);
    }

    @Test
    @DisplayName("squadLimit does not deadlock remaining teams when another team has less than basePrice left")
    void squadLimitIgnoresTeamsThatCannotAffordAnotherPlayer() {
        config.setSquadLimit(2);
        config.setTotalPlayers(6);
        beta.setRemainingBudget(500L); // below basePrice 1000 -> cannot buy a 2nd player
        List<PlayerStatus> owned = List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(10L, owned)).thenReturn(2L);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(20L, owned)).thenReturn(1L);
        when(bidRepo.findTopBidsForPlayer(100L, PageRequest.of(0, 1))).thenReturn(List.of());
        when(bidRepo.findMaxBidForPlayer(100L)).thenReturn(Optional.empty());

        SportsAuctionBid bid = service.placeBid(new BidRequest(1L, 100L, 10L, 1000L, false), 99L);
        assertThat(bid.getBidAmount()).isEqualTo(1000L);
    }

    @Test
    @DisplayName("config, stats, and team responses return accurate config-based squad and max-bid numbers")
    void returnsProperConfigAndTeamNumbers() {
        List<SportsAuctionPlayer> pool = List.of(
                SportsAuctionPlayer.builder().id(1L).config(config).playerName("A").category("Batsmen").status(PlayerStatus.SOLD).soldPrice(2000L).assignedTeam(alpha).build(),
                SportsAuctionPlayer.builder().id(2L).config(config).playerName("B").category("Batsmen").status(PlayerStatus.RETAINED).soldPrice(1000L).assignedTeam(alpha).build(),
                SportsAuctionPlayer.builder().id(3L).config(config).playerName("C").category("Bowler").status(PlayerStatus.SELLING).basePrice(1000).build(),
                SportsAuctionPlayer.builder().id(4L).config(config).playerName("D").category("Bowler").status(PlayerStatus.QUEUED).basePrice(1000).build(),
                SportsAuctionPlayer.builder().id(5L).config(config).playerName("E").category("Bowler").status(PlayerStatus.PASSED).basePrice(1000).build(),
                SportsAuctionPlayer.builder().id(6L).config(config).playerName("F").category("Bowler").status(PlayerStatus.QUEUED).basePrice(1000).build(),
                SportsAuctionPlayer.builder().id(7L).config(config).playerName("G").category("Bowler").status(PlayerStatus.WITHDRAWN).basePrice(1000).build()
        );
        alpha.setRemainingBudget(2000L);
        alpha.setSpent(3000L);
        alpha.setPlayers(List.of(pool.get(0), pool.get(1)));
        beta.setPlayers(List.of());

        when(playerRepo.findByConfigId(1L)).thenReturn(pool);
        when(playerRepo.findSellingPlayer(1L)).thenReturn(Optional.of(pool.get(2)));
        when(playerRepo.countByAssignedTeamIdAndStatusIn(10L, List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED))).thenReturn(2L);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(20L, List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED))).thenReturn(0L);

        SportsAuctionConfigResponse cfgResp = service.getConfigResponse(1L);
        assertThat(cfgResp.maxSquadSize()).isEqualTo(3);

        SportsAuctionStatsResponse stats = service.getAuctionStats(1L);
        assertThat(stats.totalPlayers()).isEqualTo(6L);
        assertThat(stats.soldPlayers()).isEqualTo(2L);
        assertThat(stats.queuedPlayers()).isEqualTo(2L);
        assertThat(stats.passedPlayers()).isEqualTo(1L);
        assertThat(stats.sellingPlayers()).isEqualTo(1L);
        assertThat(stats.withdrawnPlayers()).isEqualTo(1L);
        assertThat(stats.maxSquadSize()).isEqualTo(3);
        assertThat(stats.squadLimit()).isEqualTo(3);
        assertThat(stats.basePrice()).isEqualTo(1000);
        assertThat(stats.remainingBudget()).isEqualTo(7000L);

        List<SportsAuctionTeamResponse> teams = service.getTeamResponses(1L, true);
        SportsAuctionTeamResponse alphaResp = teams.stream().filter(t -> t.getId().equals(10L)).findFirst().orElseThrow();
        SportsAuctionTeamResponse betaResp = teams.stream().filter(t -> t.getId().equals(20L)).findFirst().orElseThrow();

        // Alpha: 2/3 acquired -> needs 1 more -> 0 future reserve -> maxBid = 2000
        assertThat(alphaResp.getAcquiredPlayers()).isEqualTo(2L);
        assertThat(alphaResp.getPlayersNeeded()).isEqualTo(1);
        assertThat(alphaResp.getSlotsRemaining()).isEqualTo(1);
        assertThat(alphaResp.getReservedForMinSquad()).isEqualTo(0L);
        assertThat(alphaResp.getMaxBidAllowed()).isEqualTo(2000L);
        assertThat(alphaResp.isCanBid()).isTrue();

        // Beta: 0/3 acquired -> needs 3 -> must reserve 2 * 1000 = 2000 -> maxBid = 3000
        assertThat(betaResp.getAcquiredPlayers()).isEqualTo(0L);
        assertThat(betaResp.getPlayersNeeded()).isEqualTo(3);
        assertThat(betaResp.getReservedForMinSquad()).isEqualTo(2000L);
        assertThat(betaResp.getMaxBidAllowed()).isEqualTo(3000L);
        assertThat(betaResp.isCanBid()).isTrue();
    }

    @Test
    @DisplayName("editLastBid updates bid team and amount while cleanly moving reserved budget")
    void editLastBidTransfersReservationAndUpdatesAmount() {
        alpha.setReservedBudget(2000L);
        SportsAuctionBid firstBid = SportsAuctionBid.builder()
                .id(11L).config(config).player(p1).team(beta).bidAmount(1000L).build();
        SportsAuctionBid lastBid = SportsAuctionBid.builder()
                .id(12L).config(config).player(p1).team(alpha).bidAmount(2000L).isRtm(false).build();
        when(bidRepo.findTopBidsForPlayer(100L, PageRequest.of(0, 2))).thenReturn(List.of(lastBid, firstBid));

        // Same team as previous bid (Beta) is rejected unless RTM
        assertThatThrownBy(() -> service.editLastBid(new EditLastBidRequest(100L, 20L, 1500L, false), 99L))
                .isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("already holds the previous highest bid");

        // Correcting Alpha's bid from ₹2000 to ₹1500 updates reservedBudget cleanly
        SportsAuctionBid edited = service.editLastBid(new EditLastBidRequest(100L, 10L, 1500L, false), 99L);
        assertThat(edited.getBidAmount()).isEqualTo(1500L);
        assertThat(alpha.getReservedBudget()).isEqualTo(1500L);
    }

    @Test
    @DisplayName("deleteLastBid removes top bid and restores previous bidder's reserved budget")
    void deleteLastBidRestoresPreviousReservation() {
        alpha.setReservedBudget(2000L);
        SportsAuctionBid topBid = SportsAuctionBid.builder()
                .id(12L).config(config).player(p1).team(alpha).bidAmount(2000L).build();
        SportsAuctionBid prevBid = SportsAuctionBid.builder()
                .id(11L).config(config).player(p1).team(beta).bidAmount(1500L).build();

        when(bidRepo.findTopBidsForPlayer(100L, PageRequest.of(0, 2))).thenReturn(List.of(topBid, prevBid));
        when(playerRepo.findByConfigIdAndStatusOrderByQueueOrderAsc(1L, PlayerStatus.SELLING)).thenReturn(List.of(p1));
        when(bidRepo.findTopBidsForPlayer(100L, PageRequest.of(0, 1))).thenReturn(List.of(prevBid));
        when(bidRepo.findMaxBidForPlayer(100L)).thenReturn(Optional.of(1500L));

        var current = service.deleteLastBid(100L, 99L);

        verify(bidRepo).delete(topBid);
        assertThat(alpha.getReservedBudget()).isEqualTo(0L);
        assertThat(beta.getReservedBudget()).isEqualTo(1500L);
        assertThat(current.currentBid()).isEqualTo(1500L);
        assertThat(current.currentBidTeamName()).isEqualTo("Beta");
    }

    @Test
    @DisplayName("updateSoldPlayer moves a sold player to another team or updates sold price while paused or live")
    void updateSoldPlayerTransfersTeamAndEditsPrice() {
        config.setStatus(SportsAuctionConfig.AuctionStatus.ACTIVE);
        p1.setStatus(PlayerStatus.SOLD);
        p1.setAssignedTeam(alpha);
        p1.setSoldPrice(2000L);
        p1.setRtmUsed(true);
        alpha.setRemainingBudget(3000L);
        alpha.setSpent(2000L);
        alpha.setRtmCardsRemaining(1);

        // Move from Alpha (₹2000 RTM) to Beta at ₹2500
        when(playerRepo.countByAssignedTeamIdAndStatusIn(20L, List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED)))
                .thenReturn(0L);

        SportsAuctionPlayer moved = service.updateSoldPlayer(
                new UpdateSoldPlayerRequest(100L, 20L, 2500L, false), 99L);

        assertThat(moved.getAssignedTeam()).isSameAs(beta);
        assertThat(moved.getSoldPrice()).isEqualTo(2500L);
        assertThat(moved.getRtmUsed()).isFalse();
        assertThat(alpha.getRemainingBudget()).isEqualTo(5000L);
        assertThat(alpha.getSpent()).isEqualTo(0L);
        assertThat(alpha.getRtmCardsRemaining()).isEqualTo(2);
        assertThat(beta.getRemainingBudget()).isEqualTo(2500L);
        assertThat(beta.getSpent()).isEqualTo(2500L);

        // Price edit on same team (Beta: ₹2500 -> ₹1500) works without squad-full block
        when(playerRepo.countByAssignedTeamIdAndStatusIn(20L, List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED)))
                .thenReturn(1L);
        SportsAuctionPlayer repriced = service.updateSoldPlayer(
                new UpdateSoldPlayerRequest(100L, 20L, 1500L, false), 99L);
        assertThat(repriced.getSoldPrice()).isEqualTo(1500L);
        assertThat(beta.getRemainingBudget()).isEqualTo(3500L);
        assertThat(beta.getSpent()).isEqualTo(1500L);
    }

    @Test
    @DisplayName("requeueSoldPlayer refunds team and puts sold player back to QUEUED")
    void requeueSoldPlayerRefundsAndRequeues() {
        p1.setStatus(PlayerStatus.SOLD);
        p1.setAssignedTeam(alpha);
        p1.setSoldPrice(2500L);
        alpha.setRemainingBudget(2500L);
        alpha.setSpent(2500L);
        when(playerRepo.findQueuedByConfig(1L)).thenReturn(List.of(
                SportsAuctionPlayer.builder().id(105L).queueOrder(4).build()));

        SportsAuctionPlayer requeued = service.requeueSoldPlayer(100L, 99L);

        assertThat(requeued.getStatus()).isEqualTo(PlayerStatus.QUEUED);
        assertThat(requeued.getAssignedTeam()).isNull();
        assertThat(requeued.getSoldPrice()).isNull();
        assertThat(requeued.getQueueOrder()).isEqualTo(5);
        assertThat(alpha.getRemainingBudget()).isEqualTo(5000L);
        assertThat(alpha.getSpent()).isEqualTo(0L);
    }
}
