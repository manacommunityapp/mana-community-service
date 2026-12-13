package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.AuctionStateException;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.service.impl.SportsAuctionTeamServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("SportsAuctionTeamServiceImpl captain changes")
class SportsAuctionCaptainChangeTest {

    @Mock private SportsAuctionTeamRepository teamRepo;
    @Mock private SportsAuctionConfigRepository configRepo;
    @Mock private AppUserRepository userRepo;
    @Mock private AuditService auditService;
    @Mock private NotificationManagementService notificationService;
    @Mock private SportsEventRepository eventRepo;
    @Mock private SportsAuctionConfigCategoryRepository auctionConfigCategoryRepo;
    @Mock private SportsEventRegistrationRepository registrationRepo;
    @Mock private SportsAuctionPlayerRepository playerRepo;

    @InjectMocks
    private SportsAuctionTeamServiceImpl service;

    private SportsAuctionConfig config;
    private SportsAuctionTeam team;
    private final AppUser oldCaptain = AppUser.builder().id(1L).fullName("Old Captain").build();
    private final AppUser newCaptain = AppUser.builder().id(2L).fullName("New Captain").build();

    @BeforeEach
    void setUp() {
        config = SportsAuctionConfig.builder().id(7L).status(SportsAuctionConfig.AuctionStatus.DRAFT).build();
        team = SportsAuctionTeam.builder().id(5L).config(config).teamName("Old Captain's Team")
                .ownerName("Old Captain").ownerUser(oldCaptain).captainUser(oldCaptain)
                .captainNomination(true).captainConfirmation(true)
                .reservedBudget(0L).players(new ArrayList<>()).build();
        when(teamRepo.findByIdWithPlayers(5L)).thenReturn(Optional.of(team));
        when(teamRepo.save(any(SportsAuctionTeam.class))).thenAnswer(inv -> inv.getArgument(0));
        when(teamRepo.findByConfigIdOrderByTeamName(7L)).thenReturn(List.of(team));
        when(userRepo.findById(2L)).thenReturn(Optional.of(newCaptain));
        when(playerRepo.findByConfigId(7L)).thenReturn(List.of());
    }

    @Test
    void withdrawingLeavesTheTeamWaitingForACaptain() {
        SportsAuctionTeam saved = service.withdrawCaptain(5L);

        assertThat(saved.getOwnerUser()).isNull();
        assertThat(saved.getCaptainUser()).isNull();
        assertThat(saved.getCaptainConfirmation()).isFalse();
        assertThat(saved.getTeamName()).isEqualTo("Old Captain's Team");
    }

    @Test
    void assigningConfirmsTheNewCaptainAndTakesThemOutOfThePool() {
        SportsAuctionPlayer own = SportsAuctionPlayer.builder().id(30L).user(newCaptain).playerName("New Captain")
                .status(SportsAuctionPlayer.PlayerStatus.QUEUED).build();
        when(playerRepo.findByConfigId(7L)).thenReturn(List.of(own));

        SportsAuctionTeam saved = service.assignCaptain(5L, 2L);

        assertThat(saved.getCaptainUser()).isEqualTo(newCaptain);
        assertThat(saved.getCaptainConfirmation()).isTrue();
        assertThat(saved.getTeamName()).isEqualTo("New Captain's Team");
        assertThat(own.getStatus()).isEqualTo(SportsAuctionPlayer.PlayerStatus.WITHDRAWN);
    }

    @Test
    void someoneWhoAlreadyCaptainsAnotherTeamIsRefused() {
        SportsAuctionTeam other = SportsAuctionTeam.builder().id(6L).teamName("Others").ownerUser(newCaptain)
                .captainNomination(true).captainConfirmation(true).build();
        when(teamRepo.findByConfigIdOrderByTeamName(7L)).thenReturn(List.of(team, other));

        assertThatThrownBy(() -> service.assignCaptain(5L, 2L))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("Others");
    }

    @Test
    void captainsCannotChangeWhileTheAuctionIsLive() {
        config.setStatus(SportsAuctionConfig.AuctionStatus.LIVE);

        assertThatThrownBy(() -> service.withdrawCaptain(5L)).isInstanceOf(AuctionStateException.class);
    }
}
