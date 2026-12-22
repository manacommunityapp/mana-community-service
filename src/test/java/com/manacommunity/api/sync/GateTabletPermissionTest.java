package com.manacommunity.api.sync;

import com.manacommunity.api.sync.dto.SyncDtos.GateAssignmentRequest;
import com.manacommunity.api.sync.dto.SyncDtos.GateBlockRequest;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = GateTabletPermissionTest.Config.class)
@DisplayName("Who may manage gate tablets")
class GateTabletPermissionTest {

    @Configuration
    @EnableMethodSecurity
    @Import(OfflineSyncController.class)
    static class Config {}

    @MockitoBean private OfflineSyncService syncService;
    @MockitoBean private GateTabletService gateTabletService;
    @Autowired private OfflineSyncController controller;

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private UserPrincipal signIn(String... authorities) {
        UserPrincipal principal = mock(UserPrincipal.class);
        org.mockito.Mockito.lenient().when(principal.getUserId()).thenReturn(9L);
        org.mockito.Mockito.lenient().when(principal.getCommunityId()).thenReturn(1L);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                principal, null, AuthorityUtils.createAuthorityList(authorities)));
        return principal;
    }

    private void assign(UserPrincipal principal) {
        controller.assignGate(principal, "tablet-a", new GateAssignmentRequest("North Gate"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_ADMIN", "ROLE_COMMUNITY_ADMIN", "ROLE_VISITORS_ADMIN", "Manage Guards"})
    void supervisorsMay(String authority) {
        UserPrincipal admin = signIn(authority);
        assign(admin);
        controller.setTabletBlocked(admin, "tablet-a", new GateBlockRequest(true));
        verify(gateTabletService).assignGate(1L, "tablet-a", "North Gate", 9L);
        verify(gateTabletService).setBlocked(1L, "tablet-a", true, 9L);

        controller.listGateAnomalies(admin);
        controller.resolveAnomaly(admin, 4L, java.util.Map.of("note", "Spoke to guard"));
        verify(syncService).getUnresolvedGateAnomalies(1L);
        verify(syncService).resolveGateAnomaly(1L, 4L, 9L, "Spoke to guard");
    }

    @Test
    void guardsMayNot() {
        UserPrincipal guard = signIn("ROLE_GUARD", "ROLE_SECURITY", "Manage Gate");
        assertThatThrownBy(() -> assign(guard)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.setTabletBlocked(guard, "tablet-a", new GateBlockRequest(false)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.listGateTablets(guard)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.listGateAnomalies(guard)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.resolveAnomaly(guard, 4L, null)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(gateTabletService, syncService);
    }
}
