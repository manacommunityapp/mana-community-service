package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.dto.AssignPlayerRequest;
import com.manacommunity.api.sports.model.SportsAuctionBid;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionPlayer.PlayerStatus;
import com.manacommunity.api.sports.model.SportsAuctionSessionLog;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Auction: captains stay out of the pool, organisers can assign a player to a team")
class SportsAuctionAssignPlayerTest {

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

    private SportsAuctionConfig config;
    private SportsAuctionTeam alpha;
    private SportsAuctionTeam beta;
    private SportsAuctionPlayer onTheBlock;

    @BeforeEach
    void liveAuction() {
        config = SportsAuctionConfig.builder().id(1L).status(SportsAuctionConfig.AuctionStatus.LIVE)
                .totalTeams(4).totalPlayers(20).basePrice(500).rtmEnabled(false).build();
        alpha = team(1L, "Alpha");
        beta = team(2L, "Beta");
        onTheBlock = player(101L, "Rohit Verma", PlayerStatus.SELLING);

        when(configRepo.findByIdForUpdate(1L)).thenReturn(Optional.of(config));
        when(playerRepo.findById(101L)).thenReturn(Optional.of(onTheBlock));
        when(playerRepo.findByIdForUpdate(101L)).thenReturn(Optional.of(onTheBlock));
        when(teamRepo.findByIdForUpdate(1L)).thenReturn(Optional.of(alpha));
        when(teamRepo.findByIdForUpdate(2L)).thenReturn(Optional.of(beta));
        when(teamRepo.findByConfigIdOrderByTeamName(1L)).thenReturn(List.of(alpha, beta));
        when(playerRepo.save(any(SportsAuctionPlayer.class))).thenAnswer(inv -> inv.getArgument(0));
        when(playerRepo.countByAssignedTeamIdAndStatusIn(anyLong(), any())).thenReturn(0L);
    }

    private SportsAuctionTeam team(Long id, String name) {
        return SportsAuctionTeam.builder().id(id).config(config).teamName(name)
                .totalBudget(10_000L).remainingBudget(10_000L).spent(0L).rtmCardsRemaining(2)
                .captainNomination(true).captainConfirmation(true).build();
    }

    private SportsAuctionPlayer player(Long id, String name, PlayerStatus status) {
        return SportsAuctionPlayer.builder().id(id).config(config).playerName(name).category("Open")
                .basePrice(500).queueOrder(1).status(status).build();
    }

    private SportsAuctionPlayer assign(Long teamId, long amount) {
        return auctionService.assignPlayer(new AssignPlayerRequest(101L, teamId, amount), 9L);
    }

    @Test
    @DisplayName("sells the player to the chosen team at the entered amount")
    void assignsAtTheEnteredAmount() {
        SportsAuctionPlayer sold = assign(1L, 1_200);

        assertThat(sold.getStatus()).isEqualTo(PlayerStatus.SOLD);
        assertThat(sold.getSoldPrice()).isEqualTo(1_200L);
        assertThat(sold.getAssignedTeam()).isSameAs(alpha);
        assertThat(alpha.getSpent()).isEqualTo(1_200L);
        assertThat(alpha.getRemainingBudget()).isEqualTo(8_800L);

        ArgumentCaptor<SportsAuctionSessionLog> logged = ArgumentCaptor.forClass(SportsAuctionSessionLog.class);
        verify(logRepo).save(logged.capture());
        assertThat(logged.getValue().getAction()).isEqualTo("PLAYER_SOLD");
        assertThat(logged.getValue().getAmount()).isEqualTo(1_200L);
        assertThat(logged.getValue().getNotes()).contains("assigned by organiser");
        verify(auctionWs).broadcastPlayerSold(any(), any());
    }

    @Test
    @DisplayName("an unsold player can be assigned too")
    void assignsAnUnsoldPlayer() {
        onTheBlock.setStatus(PlayerStatus.PASSED);

        assertThat(assign(2L, 500).getStatus()).isEqualTo(PlayerStatus.SOLD);
    }

    @Test
    @DisplayName("the amount cannot be below the base price")
    void refusesAnAmountBelowBase() {
        assertThatThrownBy(() -> assign(1L, 499)).isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("base price of ₹500");
        assertThat(alpha.getSpent()).isZero();
    }

    @Test
    @DisplayName("the amount cannot be more than the team has left")
    void refusesAnAmountOverTheBudget() {
        assertThatThrownBy(() -> assign(1L, 10_001)).isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("Team budget insufficient");
        assertThat(onTheBlock.getStatus()).isEqualTo(PlayerStatus.SELLING);
    }

    @Test
    @DisplayName("a budget already held by the player's leading bid is released and counted again")
    void releasesTheLeadingBidReservation() {
        beta.setReservedBudget(1_000L);
        when(bidRepo.findTopBidsForPlayer(anyLong(), any())).thenReturn(
                List.of(SportsAuctionBid.builder().team(beta).bidAmount(1_000L).build()));

        assign(1L, 700);

        assertThat(beta.getReservedBudget()).isZero();
        assertThat(alpha.getSpent()).isEqualTo(700L);
    }

    @Test
    @DisplayName("the team that held the leading bid can be given the player for the full remaining budget")
    void theLeadingTeamCanBeAssignedAtItsFullBudget() {
        alpha.setReservedBudget(1_000L);
        when(bidRepo.findTopBidsForPlayer(anyLong(), any())).thenReturn(
                List.of(SportsAuctionBid.builder().team(alpha).bidAmount(1_000L).build()));

        assertThat(assign(1L, 10_000).getSoldPrice()).isEqualTo(10_000L);
    }

    @Test
    @DisplayName("only while the auction is live")
    void refusesWhenTheAuctionIsNotLive() {
        config.setStatus(SportsAuctionConfig.AuctionStatus.ACTIVE);

        assertThatThrownBy(() -> assign(1L, 500)).isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("not LIVE");
    }

    @Test
    @DisplayName("a player who is already sold cannot be assigned again")
    void refusesASoldPlayer() {
        onTheBlock.setStatus(PlayerStatus.SOLD);

        assertThatThrownBy(() -> assign(1L, 500)).isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("cannot be assigned");
    }

    @Test
    @DisplayName("a team with a full squad cannot be given another player")
    void refusesAFullSquad() {
        when(playerRepo.countByAssignedTeamIdAndStatusIn(anyLong(), any())).thenReturn(5L); // 20 players / 4 teams

        assertThatThrownBy(() -> assign(1L, 500)).isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("squad is full");
    }

    @Test
    @DisplayName("the squad limit applies to assigned players too")
    void respectsTheSquadLimit() {
        config.setSquadLimit(1);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(1L, List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED))).thenReturn(1L);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(2L, List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED))).thenReturn(0L);

        assertThatThrownBy(() -> assign(1L, 500)).isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("Squad limit reached");
    }

    @Test
    @DisplayName("a team whose captain is not confirmed does not hold the others up")
    void anUnconfirmedTeamIsNotCounted() {
        config.setSquadLimit(2);
        SportsAuctionTeam pending = team(3L, "Pending Team");
        pending.setCaptainConfirmation(false); // nominated, not yet confirmed: not on the auction screens
        when(teamRepo.findByConfigIdOrderByTeamName(1L)).thenReturn(List.of(alpha, beta, pending));
        List<PlayerStatus> owned = List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(1L, owned)).thenReturn(2L);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(2L, owned)).thenReturn(2L);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(3L, owned)).thenReturn(0L);

        assertThat(assign(1L, 500).getStatus()).isEqualTo(PlayerStatus.SOLD);
    }

    @Test
    @DisplayName("the refusal names the teams that are still below the limit")
    void theRefusalNamesTheTeamsBelow() {
        config.setSquadLimit(2);
        List<PlayerStatus> owned = List.of(PlayerStatus.SOLD, PlayerStatus.RETAINED);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(1L, owned)).thenReturn(2L);
        when(playerRepo.countByAssignedTeamIdAndStatusIn(2L, owned)).thenReturn(1L);

        assertThatThrownBy(() -> assign(1L, 500)).isInstanceOf(AuctionStateException.class)
                .hasMessageContaining("Still below 2: Beta (1).");
    }

    // ── Captains ──────────────────────────────────────────────────────────────

    @Test
    @DisplayName("a player who registered with the role Captain is not drawn, even when no team is theirs")
    void playersRegisteredAsCaptainAreNotDrawn() {
        onTheBlock.setStatus(PlayerStatus.QUEUED);
        SportsAuctionPlayer captain = player(301L, "Meera Nair", PlayerStatus.QUEUED);
        captain.setPlayerRole("Captain");
        SportsAuctionPlayer viceCaptain = player(302L, "Isha Rao", PlayerStatus.QUEUED);
        viceCaptain.setPlayerRole("Vice Captain");
        SportsAuctionPlayer unsoldCaptain = player(303L, "Dev Nair", PlayerStatus.PASSED);
        unsoldCaptain.setPlayerRole("captain");
        SportsAuctionPlayer soldCaptain = player(304L, "Arjun Das", PlayerStatus.SOLD);
        soldCaptain.setPlayerRole("Captain");

        when(teamRepo.findByConfigIdOrderByTeamName(1L)).thenReturn(List.of());
        when(playerRepo.findSellingPlayer(1L)).thenReturn(Optional.empty());
        when(playerRepo.findByConfigId(1L)).thenReturn(List.of(captain, viceCaptain, unsoldCaptain, soldCaptain));
        when(playerRepo.findQueuedByConfig(1L)).thenReturn(List.of(viceCaptain));
        when(playerRepo.findByIdForUpdate(302L)).thenReturn(Optional.of(viceCaptain));

        auctionService.pickRandomPlayer(1L);

        assertThat(captain.getStatus()).isEqualTo(PlayerStatus.WITHDRAWN);
        assertThat(unsoldCaptain.getStatus()).isEqualTo(PlayerStatus.WITHDRAWN);
        assertThat(soldCaptain.getStatus()).isEqualTo(PlayerStatus.SOLD);
        assertThat(viceCaptain.getStatus()).isEqualTo(PlayerStatus.SELLING);
    }

    private AppUser account(Long id, String fullName) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setFullName(fullName);
        return user;
    }

    @Test
    @DisplayName("drawing the next player withdraws a captain's own entry but keeps a family member's")
    void captainsAreNotDrawn() {
        AppUser captain = account(7L, "Chethan Kumar");
        alpha.setOwnerUser(captain);
        alpha.setCaptainUser(captain);

        onTheBlock.setStatus(PlayerStatus.QUEUED); // nobody is on the block
        SportsAuctionPlayer captainEntry = player(201L, "Chethan Kumar", PlayerStatus.QUEUED);
        captainEntry.setUser(captain);
        SportsAuctionPlayer familyMember = player(202L, "Aarav Kumar", PlayerStatus.QUEUED);
        familyMember.setUser(captain);
        SportsAuctionPlayer stranger = player(203L, "Meera Nair", PlayerStatus.QUEUED);
        stranger.setUser(account(8L, "Meera Nair"));
        SportsAuctionPlayer alreadySold = player(204L, "Chethan Kumar", PlayerStatus.SOLD);
        alreadySold.setUser(captain);

        when(playerRepo.findSellingPlayer(1L)).thenReturn(Optional.empty());
        when(playerRepo.findByConfigId(1L)).thenReturn(List.of(captainEntry, familyMember, stranger, alreadySold));
        when(playerRepo.findQueuedByConfig(1L)).thenReturn(List.of(familyMember));
        when(playerRepo.findByIdForUpdate(202L)).thenReturn(Optional.of(familyMember));

        auctionService.pickRandomPlayer(1L);

        assertThat(captainEntry.getStatus()).isEqualTo(PlayerStatus.WITHDRAWN);
        assertThat(familyMember.getStatus()).isEqualTo(PlayerStatus.SELLING);
        assertThat(stranger.getStatus()).isEqualTo(PlayerStatus.QUEUED);
        assertThat(alreadySold.getStatus()).isEqualTo(PlayerStatus.SOLD);
    }

    @Test
    @DisplayName("drawing the next player withdraws an Under-18 family-member captain while keeping their sibling")
    void under18FamilyMemberCaptainIsWithdrawnWhileSiblingIsDrawn() {
        AppUser parent = account(7L, "Chethan Kumar");
        alpha.setOwnerUser(parent);
        alpha.setCaptainUser(parent);
        alpha.setOwnerName("Aarav Kumar");

        onTheBlock.setStatus(PlayerStatus.QUEUED);
        SportsAuctionPlayer childCaptain = player(201L, "Aarav Kumar", PlayerStatus.QUEUED);
        childCaptain.setPlayerRole("Batsman");
        childCaptain.setUser(parent);
        SportsAuctionPlayer sibling = player(202L, "Diya Kumar", PlayerStatus.QUEUED);
        sibling.setPlayerRole("Bowler");
        sibling.setUser(parent);

        when(playerRepo.findSellingPlayer(1L)).thenReturn(Optional.empty());
        when(playerRepo.findByConfigId(1L)).thenReturn(List.of(childCaptain, sibling));
        when(playerRepo.findQueuedByConfig(1L)).thenReturn(List.of(sibling));
        when(playerRepo.findByIdForUpdate(202L)).thenReturn(Optional.of(sibling));

        auctionService.pickRandomPlayer(1L);

        assertThat(childCaptain.getStatus()).isEqualTo(PlayerStatus.WITHDRAWN);
        assertThat(sibling.getStatus()).isEqualTo(PlayerStatus.SELLING);
    }
}
