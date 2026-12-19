package com.manacommunity.api.unit.service;

import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.dto.SportsAuctionStatsResponse;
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
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Auction stats leave out captains and teams without a confirmed captain")
class SportsAuctionStatsTest {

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

    @BeforeEach
    void config() {
        config = SportsAuctionConfig.builder().id(1L).status(SportsAuctionConfig.AuctionStatus.LIVE).build();
        when(configRepo.findById(1L)).thenReturn(Optional.of(config));
    }

    private AppUser account(Long id, String name) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setFullName(name);
        return user;
    }

    private SportsAuctionTeam team(Long id, String name, AppUser captain, boolean confirmed, long budget, long spent) {
        return SportsAuctionTeam.builder().id(id).config(config).teamName(name)
                .ownerUser(captain).captainUser(captain)
                .captainNomination(true).captainConfirmation(confirmed)
                .totalBudget(budget).remainingBudget(budget - spent).spent(spent).build();
    }

    private SportsAuctionPlayer player(Long id, String name, String role, PlayerStatus status, AppUser user) {
        return SportsAuctionPlayer.builder().id(id).config(config).playerName(name).playerRole(role)
                .category("Open").queueOrder(1).status(status).user(user).build();
    }

    @Test
    @DisplayName("counts only auctionable players, sold players, and the teams that take part")
    void leavesOutCaptainsAndUnconfirmedTeams() {
        AppUser chethan = account(7L, "Chethan Kumar");
        AppUser meera = account(8L, "Meera Nair");
        AppUser pendingNominee = account(9L, "Pending Nominee");
        when(teamRepo.findByConfigIdOrderByTeamName(1L)).thenReturn(List.of(
                team(1L, "Alpha", chethan, true, 100_000, 40_000),
                team(2L, "Beta", meera, true, 100_000, 60_000),
                team(3L, "Waiting", pendingNominee, false, 100_000, 0)));
        when(playerRepo.findByConfigId(1L)).thenReturn(List.of(
                player(1L, "Ravi Rao", "Batter", PlayerStatus.SOLD, null),
                player(2L, "Isha Rao", "Bowler", PlayerStatus.SOLD, null),
                player(3L, "Dev Nair", "Batter", PlayerStatus.QUEUED, null),
                player(4L, "Arjun Das", "Batter", PlayerStatus.QUEUED, null),
                player(5L, "Chethan Kumar", "Batter", PlayerStatus.QUEUED, chethan),      // a team captain
                player(6L, "Aarav Kumar", "Batter", PlayerStatus.QUEUED, chethan),         // the captain's child
                player(7L, "Sana Iyer", "Captain", PlayerStatus.QUEUED, null),             // registered as Captain
                player(8L, "Old Entry", "Batter", PlayerStatus.WITHDRAWN, null)));

        SportsAuctionStatsResponse stats = auctionService.getAuctionStats(1L);

        assertThat(stats.totalPlayers()).isEqualTo(5);   // Ravi, Isha, Dev, Arjun, Aarav
        assertThat(stats.soldPlayers()).isEqualTo(2);
        assertThat(stats.queuedPlayers()).isEqualTo(3);  // Dev, Arjun, Aarav
        assertThat(stats.totalTeams()).isEqualTo(2);     // "Waiting" has no confirmed captain
        assertThat(stats.totalBudget()).isEqualTo(200_000);
        assertThat(stats.totalSpent()).isEqualTo(100_000);
    }

    @Test
    @DisplayName("before the pool exists, the registered players minus captains are counted")
    void countsRegistrationsBeforeThePoolIsBuilt() {
        com.manacommunity.api.sports.model.SportsEvent event = new com.manacommunity.api.sports.model.SportsEvent();
        event.setId(10L);
        config.setEvent(event);
        AppUser chethan = account(7L, "Chethan Kumar");
        when(teamRepo.findByConfigIdOrderByTeamName(1L)).thenReturn(List.of(team(1L, "Alpha", chethan, true, 100_000, 0)));
        when(playerRepo.findByConfigId(1L)).thenReturn(List.of());
        var confirmed = com.manacommunity.api.sports.model.SportsEventRegistration.RegistrationStatus.CONFIRMED;
        when(registrationRepo.findByEventIdAndStatus(10L, confirmed)).thenReturn(List.of(
                registration("Ravi Rao", "Standard Player", null),
                registration("Chethan Kumar", "Standard Player", chethan),
                registration("Sana Iyer", "Captain", null),
                registration("Vice Captain Player", "Vice Captain", null)));

        assertThat(auctionService.getAuctionStats(1L).totalPlayers()).isEqualTo(2);
    }

    private com.manacommunity.api.sports.model.SportsEventRegistration registration(String name, String role, AppUser user) {
        var reg = new com.manacommunity.api.sports.model.SportsEventRegistration();
        reg.setPlayerName(name);
        reg.setRole(role);
        reg.setUser(user);
        return reg;
    }

    @Test
    @DisplayName("excludes Under-18 family-member captain matched via team ownerName while keeping sibling")
    void excludesUnder18FamilyMemberCaptain() {
        AppUser parent = account(7L, "Chethan Kumar");
        SportsAuctionTeam u18Team = team(1L, "U18 Warriors", parent, true, 100_000, 0);
        u18Team.setOwnerName("Aarav Kumar");
        when(teamRepo.findByConfigIdOrderByTeamName(1L)).thenReturn(List.of(u18Team));
        when(playerRepo.findByConfigId(1L)).thenReturn(List.of(
                player(5L, "Aarav Kumar", "Batter", PlayerStatus.QUEUED, parent),
                player(6L, "Diya Kumar", "Bowler", PlayerStatus.QUEUED, parent)));

        SportsAuctionStatsResponse stats = auctionService.getAuctionStats(1L);

        assertThat(stats.totalPlayers()).isEqualTo(1);
        assertThat(stats.queuedPlayers()).isEqualTo(1);
    }
}
