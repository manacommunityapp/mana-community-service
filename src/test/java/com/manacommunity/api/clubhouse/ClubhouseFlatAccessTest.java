package com.manacommunity.api.clubhouse;

import com.manacommunity.api.clubhouse.controller.ClubhouseController;
import com.manacommunity.api.clubhouse.dto.ClubhouseDtos.*;
import com.manacommunity.api.clubhouse.service.ClubhouseFlatAccess;
import com.manacommunity.api.clubhouse.service.ClubhousePosService;
import com.manacommunity.api.clubhouse.service.GuestPassTurnstileService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.rbac.service.CrossSocietyTenantGuard;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** A resident must not read, approve or bill another flat's clubhouse tab or passes. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ClubhouseFlatAccessTest {

    private static final long SOCIETY = 10L;
    private static final long MY_FLAT = 42L;
    private static final long NEIGHBOUR = 43L;

    @Mock private ClubhousePosService posService;
    @Mock private GuestPassTurnstileService passService;
    @Mock private CrossSocietyTenantGuard tenantGuard;
    @Mock private LoggedInUserService loggedInUserService;
    @Mock private CommunityMembershipService membershipService;
    @Mock private CommunityFlatRepository flatRepository;

    private ClubhouseController controller;
    private ClubhouseFlatAccess access;

    @BeforeEach
    void setUp() {
        access = new ClubhouseFlatAccess(membershipService, flatRepository);
        controller = new ClubhouseController(posService, passService, tenantGuard, loggedInUserService, access, flatRepository);
        Community community = Community.builder().id(SOCIETY).build();
        CommunityFlat mine = CommunityFlat.builder().id(MY_FLAT).community(community).towerBlock("A").flatNumber("101").build();
        CommunityFlat neighbour = CommunityFlat.builder().id(NEIGHBOUR).community(community).towerBlock("A").flatNumber("102").build();
        CommunityFlat elsewhere = CommunityFlat.builder().id(99L).community(Community.builder().id(77L).build()).build();
        when(flatRepository.findById(MY_FLAT)).thenReturn(Optional.of(mine));
        when(flatRepository.findById(NEIGHBOUR)).thenReturn(Optional.of(neighbour));
        when(flatRepository.findById(99L)).thenReturn(Optional.of(elsewhere));
        when(membershipService.isUserAuthorizedForProperty(any(), eq(SOCIETY), eq(MY_FLAT))).thenReturn(true);
        when(membershipService.isUserAuthorizedForProperty(any(), eq(SOCIETY), eq(NEIGHBOUR))).thenReturn(false);
    }

    private UserPrincipal as(String role) {
        AppUser user = AppUser.builder().id(5L).role(role).community(Community.builder().id(SOCIETY).build()).build();
        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getCommunityId()).thenReturn(SOCIETY);
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_" + role))).when(principal).getAuthorities();
        when(loggedInUserService.resolve(principal)).thenReturn(user);
        return principal;
    }

    @Test
    void aResidentSeesOnlyTheirOwnFlatsTab() {
        UserPrincipal resident = as("RESIDENT");

        controller.getFlatAccount(SOCIETY, MY_FLAT, null, resident);
        assertThatThrownBy(() -> controller.getFlatAccount(SOCIETY, NEIGHBOUR, null, resident))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.listPendingChallenges(SOCIETY, NEIGHBOUR, resident))
                .isInstanceOf(AccessDeniedException.class);
        verify(posService, never()).getOrProvisionAccount(SOCIETY, NEIGHBOUR, null);
    }

    @Test
    void counterStaffServeAnyFlatButOnlyInTheirSociety() {
        UserPrincipal staff = as("STAFF");

        controller.getFlatAccount(SOCIETY, NEIGHBOUR, null, staff);
        assertThatThrownBy(() -> controller.getFlatAccount(SOCIETY, 99L, null, staff))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.getFlatAccount(SOCIETY, 12345L, null, staff))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void onlyTheFlatsResidentsCanApproveAChargeOnItsTab() {
        UUID challenge = UUID.randomUUID();
        when(posService.challengeScope(challenge)).thenReturn(new FlatScope(SOCIETY, NEIGHBOUR));
        ApproveChallengeRequest approve = new ApproveChallengeRequest("me", true);

        assertThatThrownBy(() -> controller.resolvePushChallenge(challenge, approve, as("RESIDENT")))
                .isInstanceOf(AccessDeniedException.class);
        // Not even staff or an admin: the approval is the resident's own confirmation.
        assertThatThrownBy(() -> controller.resolvePushChallenge(challenge, approve, as("ADMIN")))
                .isInstanceOf(AccessDeniedException.class);
        verify(posService, never()).resolvePushChallenge(any(), any());

        when(posService.challengeScope(challenge)).thenReturn(new FlatScope(SOCIETY, MY_FLAT));
        controller.resolvePushChallenge(challenge, approve, as("RESIDENT"));
        verify(posService).resolvePushChallenge(challenge, approve);
    }

    @Test
    void aResidentCannotBillGuestPassesToAnotherFlat() {
        UserPrincipal resident = as("RESIDENT");
        IssueGuestPassesRequest toNeighbour = mock(IssueGuestPassesRequest.class);
        when(toNeighbour.societyId()).thenReturn(SOCIETY);
        when(toNeighbour.flatId()).thenReturn(NEIGHBOUR);

        assertThatThrownBy(() -> controller.issueGuestPasses(toNeighbour, resident)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.listFlatPasses(SOCIETY, NEIGHBOUR, null, resident)).isInstanceOf(AccessDeniedException.class);
        verify(passService, never()).issueGuestPasses(any());
    }

    @Test
    void aResidentCannotCancelAnotherFlatsPass() {
        UUID pass = UUID.randomUUID();
        when(passService.passScope(pass)).thenReturn(new FlatScope(SOCIETY, NEIGHBOUR));

        assertThatThrownBy(() -> controller.cancelGuestPass(pass, as("RESIDENT"))).isInstanceOf(AccessDeniedException.class);
        verify(passService, never()).cancelGuestPass(any());
    }

    @Test
    void theCounterCanOnlyChargeAFlatInItsSociety() {
        UserPrincipal staff = as("STAFF");
        PosOrderRequest elsewhere = new PosOrderRequest(SOCIETY, 99L, null, "T1", "Cafe", null, "Coffee",
                10_000L, 500L, null, "PIN", "1234", null);

        assertThatThrownBy(() -> controller.authorizePosOrder(elsewhere, staff)).isInstanceOf(AccessDeniedException.class);
        verify(posService, never()).authorizeOrder(any());
    }

    @Test
    void onlyTheFlatsResidentsSetItsTabPin() {
        controller.setTabPin(new SetTabPinRequest(SOCIETY, MY_FLAT, "5073"), as("RESIDENT"));
        verify(posService).setTabPin(SOCIETY, MY_FLAT, "5073");

        assertThatThrownBy(() -> controller.setTabPin(new SetTabPinRequest(SOCIETY, NEIGHBOUR, "5073"), as("RESIDENT")))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.setTabPin(new SetTabPinRequest(SOCIETY, NEIGHBOUR, "5073"), as("ADMIN")))
                .isInstanceOf(AccessDeniedException.class);
        verify(posService, never()).setTabPin(SOCIETY, NEIGHBOUR, "5073");
    }

    @Test
    void theCounterCanOnlyCheckChargesInItsOwnSociety() {
        UUID challenge = UUID.randomUUID();
        when(posService.challengeScope(challenge)).thenReturn(new FlatScope(77L, 99L));

        assertThatThrownBy(() -> controller.getChallenge(challenge, as("STAFF"))).isInstanceOf(AccessDeniedException.class);
        verify(posService, never()).getChallenge(any());
    }

    @Test
    void theCounterFindsAFlatByTowerAndNumber() {
        CommunityFlat flat = CommunityFlat.builder().id(NEIGHBOUR).towerBlock("A").flatNumber("102").build();
        when(flatRepository.findByCommunityIdAndTowerBlockIgnoreCaseAndFlatNumberIgnoreCase(SOCIETY, "a", "102"))
                .thenReturn(Optional.of(flat));

        CounterFlatDto found = controller.findFlat(SOCIETY, " a ", "102 ", as("STAFF")).getBody();

        assertThat(found).isNotNull();
        assertThat(found.flatId()).isEqualTo(NEIGHBOUR);
        assertThat(found.unitCode()).isEqualTo("A-102");
    }
}
