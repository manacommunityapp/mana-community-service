package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.service.ChatService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.sports.dto.SportsAuctionTeamRequest;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.service.impl.SportsAuctionTeamServiceImpl;
import com.manacommunity.api.sports.util.AuctionCaptains;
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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/**
 * A team created without a captain stays without one. The organiser who created it used to be saved as
 * owner and captain, which kept their own player entry out of the auction.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("A team without a captain")
class SportsTeamWithoutCaptainTest {

    private static final Long ORGANISER = 1L;
    private static final Long PLAYER = 2L;

    @Mock private SportsAuctionTeamRepository teamRepo;
    @Mock private SportsAuctionConfigRepository configRepo;
    @Mock private SportsAuctionPlayerRepository playerRepo;
    @Mock private AppUserRepository userRepo;
    @Mock private AuditService auditService;
    @Mock private NotificationManagementService notificationService;
    @Mock private ChatService chatService;
    @Mock private SportsEventRepository eventRepo;
    @Mock private SportsAuctionConfigCategoryRepository auctionConfigCategoryRepo;

    @InjectMocks
    private SportsAuctionTeamServiceImpl service;

    private SportsAuctionTeam createTeam(Long captainId) {
        SportsAuctionConfig config = SportsAuctionConfig.builder()
                .id(2L).status(SportsAuctionConfig.AuctionStatus.DRAFT).build();
        when(configRepo.findById(2L)).thenReturn(Optional.of(config));
        for (Long id : List.of(ORGANISER, PLAYER)) {
            when(userRepo.findById(id))
                    .thenReturn(Optional.of(AppUser.builder().id(id).fullName("User " + id).build()));
        }
        when(teamRepo.save(any(SportsAuctionTeam.class))).thenAnswer(inv -> inv.getArgument(0));

        return service.createTeam(
                new SportsAuctionTeamRequest(2L, "Falcons", "Typed Name", captainId, "#000000", 10_000L),
                ORGANISER);
    }

    @Test
    @DisplayName("has no owner, captain or captain name")
    void createdWithoutCaptain_staysEmpty() {
        SportsAuctionTeam team = createTeam(null);

        assertThat(team.getOwnerUser()).isNull();
        assertThat(team.getCaptainUser()).isNull();
        assertThat(team.getOwnerName()).isNull();
        assertThat(AuctionCaptains.captainUserIds(List.of(team))).isEmpty();
        verify(notificationService, never()).createNotification(
                anyLong(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("is still given its captain when one is chosen")
    void createdWithCaptain_appointsThem() {
        SportsAuctionTeam team = createTeam(PLAYER);

        assertThat(team.getOwnerUser().getId()).isEqualTo(PLAYER);
        assertThat(team.getCaptainUser().getId()).isEqualTo(PLAYER);
        assertThat(team.getOwnerName()).isEqualTo("User " + PLAYER);
        assertThat(team.getCaptainConfirmation()).isTrue();
    }

    @Test
    @DisplayName("can be dissolved by an organiser")
    void withoutCaptain_organiserCanDissolve() {
        SportsAuctionTeam team = SportsAuctionTeam.builder().id(10L).build();
        when(teamRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(team));

        service.dissolveTeam(10L, ORGANISER);

        verify(teamRepo).delete(team);
    }

    @Test
    @DisplayName("is not confused with a captain's team, which only they can dissolve")
    void withCaptain_othersCannotDissolve() {
        AppUser captain = AppUser.builder().id(PLAYER).build();
        SportsAuctionTeam team = SportsAuctionTeam.builder().id(10L).ownerUser(captain).captainUser(captain).build();
        when(teamRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(team));

        assertThatThrownBy(() -> service.dissolveTeam(10L, ORGANISER))
                .isInstanceOf(InvalidInputException.class);
        verify(teamRepo, never()).delete(any());
    }
}
