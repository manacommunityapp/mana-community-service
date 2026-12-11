package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.service.impl.SportsAuctionTeamServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * Covers gaps found in the team-lifecycle audit: confirmCaptain used to accept
 * confirm=true even without a nomination, and leaveTeam/dissolveTeam took no row
 * lock, no LIVE-auction guard, and leaveTeam could NPE on a null remainingBudget.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("SportsAuctionTeamServiceImpl lifecycle guards")
class SportsAuctionTeamLifecycleGuardsTest {

    @Mock private SportsAuctionTeamRepository teamRepo;
    @Mock private SportsAuctionConfigRepository configRepo;
    @Mock private AppUserRepository userRepo;
    @Mock private AuditService auditService;
    @Mock private NotificationManagementService notificationService;
    @Mock private SportsEventRepository eventRepo;
    @Mock private SportsAuctionConfigCategoryRepository auctionConfigCategoryRepo;

    @InjectMocks
    private SportsAuctionTeamServiceImpl auctionTeamService;

    @Test
    @DisplayName("confirmCaptain rejects confirm=true when the captain was never nominated")
    void confirmCaptain_withoutNomination_throws() {
        AppUser owner = AppUser.builder().id(1L).build();
        SportsAuctionTeam team = SportsAuctionTeam.builder()
                .id(10L).ownerUser(owner).captainUser(owner).captainNomination(false).build();
        when(teamRepo.findByIdWithPlayers(10L)).thenReturn(Optional.of(team));

        assertThatThrownBy(() -> auctionTeamService.confirmCaptain(10L, true, 1L, false))
                .isInstanceOf(InvalidInputException.class);
        verify(teamRepo, never()).save(any());
    }

    @Test
    @DisplayName("confirmCaptain allows confirm=true once nominated")
    void confirmCaptain_withNomination_succeeds() {
        AppUser owner = AppUser.builder().id(1L).build();
        SportsAuctionTeam team = SportsAuctionTeam.builder()
                .id(10L).ownerUser(owner).captainUser(owner).captainNomination(true).build();
        when(teamRepo.findByIdWithPlayers(10L)).thenReturn(Optional.of(team));
        when(teamRepo.save(any(SportsAuctionTeam.class))).thenAnswer(inv -> inv.getArgument(0));

        SportsAuctionTeam saved = auctionTeamService.confirmCaptain(10L, true, 1L, false);
        assertThat(saved.getCaptainConfirmation()).isTrue();
    }

    @Test
    @DisplayName("leaveTeam is rejected while the auction is LIVE")
    void leaveTeam_whenAuctionLive_throws() {
        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(2L).status(SportsAuctionConfig.AuctionStatus.LIVE).build();
        AppUser owner = AppUser.builder().id(1L).build();
        SportsAuctionTeam team = SportsAuctionTeam.builder()
                .id(10L).config(config).ownerUser(owner).build();
        when(teamRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(team));

        assertThatThrownBy(() -> auctionTeamService.leaveTeam(10L, 99L))
                .isInstanceOf(AuctionStateException.class);
    }

    @Test
    @DisplayName("dissolveTeam is rejected while the auction is LIVE")
    void dissolveTeam_whenAuctionLive_throws() {
        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(2L).status(SportsAuctionConfig.AuctionStatus.LIVE).build();
        AppUser owner = AppUser.builder().id(1L).build();
        SportsAuctionTeam team = SportsAuctionTeam.builder()
                .id(10L).config(config).ownerUser(owner).build();
        when(teamRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(team));

        assertThatThrownBy(() -> auctionTeamService.dissolveTeam(10L, 1L))
                .isInstanceOf(AuctionStateException.class);
        verify(teamRepo, never()).delete(any());
    }

    @Test
    @DisplayName("leaveTeam does not NPE when the team's remainingBudget is null")
    void leaveTeam_withNullRemainingBudget_doesNotThrow() {
        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(2L).status(SportsAuctionConfig.AuctionStatus.DRAFT).build();
        AppUser owner = AppUser.builder().id(1L).build();
        AppUser leaver = AppUser.builder().id(99L).build();
        SportsAuctionPlayer player = SportsAuctionPlayer.builder()
                .id(5L).user(leaver).soldPrice(2000L).build();
        SportsAuctionTeam team = SportsAuctionTeam.builder()
                .id(10L).config(config).ownerUser(owner)
                .remainingBudget(null).spent(5000L)
                .players(List.of(player))
                .build();
        when(teamRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(team));
        when(teamRepo.save(any(SportsAuctionTeam.class))).thenAnswer(inv -> inv.getArgument(0));

        auctionTeamService.leaveTeam(10L, 99L);

        assertThat(team.getRemainingBudget()).isEqualTo(2000L);
        assertThat(team.getSpent()).isEqualTo(3000L);
    }
}
