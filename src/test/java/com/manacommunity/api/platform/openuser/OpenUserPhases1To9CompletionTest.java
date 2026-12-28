package com.manacommunity.api.platform.openuser;

import com.manacommunity.api.exception.ModuleNotEnabledException;
import com.manacommunity.api.module.ModuleRequired;
import com.manacommunity.api.module.ModuleRequiredAspect;
import com.manacommunity.api.search.adapter.TripSearchAdapter;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.trip.repository.TripRepository;
import com.manacommunity.api.user.dto.AuthResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.security.JwtTokenProvider;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.service.impl.AuthServiceImpl;
import org.aspectj.lang.JoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.annotation.Annotation;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DisplayName("Open User Platform Phases 1-9 completion tests")
class OpenUserPhases1To9CompletionTest {

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static ModuleRequired moduleRequired(String key, boolean allowOpen) {
        return new ModuleRequired() {
            @Override public String value() { return key; }
            @Override public boolean allowOpenUsers() { return allowOpen; }
            @Override public Class<? extends Annotation> annotationType() { return ModuleRequired.class; }
        };
    }

    @Test
    @DisplayName("Phase 7/8: ModuleRequiredAspect allows standalone open users when allowOpenUsers=true, still blocks disabled communities")
    void moduleRequiredAspect_openUsersVsDisabledCommunity() {
        CommunityModuleService moduleService = mock(CommunityModuleService.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);
        ModuleRequiredAspect aspect = new ModuleRequiredAspect(moduleService, loggedIn);
        JoinPoint jp = mock(JoinPoint.class);

        AppUser standalone = new AppUser();
        standalone.setId(10L);
        standalone.setRole("MEMBER");
        standalone.setCommunity(null);
        UserPrincipal standalonePrincipal = new UserPrincipal(10L, "open@mana.test", "", List.of(), standalone, null);
        when(loggedIn.resolve(standalonePrincipal)).thenReturn(standalone);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(standalonePrincipal, null, List.of()));

        // allowOpenUsers=true lets standalone user browse Jewellery storefront
        assertDoesNotThrow(() -> aspect.checkModule(jp, moduleRequired("JEWELLERY", true)));
        verifyNoInteractions(moduleService);

        // allowOpenUsers=false still enforces assertEnabled for standalone user
        doThrow(new ModuleNotEnabledException(null, "JEWELLERY"))
                .when(moduleService).assertEnabled(null, "JEWELLERY");
        assertThrows(ModuleNotEnabledException.class,
                () -> aspect.checkModule(jp, moduleRequired("JEWELLERY", false)));

        // Resident of a community with JEWELLERY disabled is STILL blocked even if allowOpenUsers=true
        UserPrincipal residentPrincipal = new UserPrincipal(20L, "res@mana.test", "", List.of(), standalone, 42L);
        when(loggedIn.resolve(residentPrincipal)).thenReturn(standalone);
        doThrow(new ModuleNotEnabledException(42L, "JEWELLERY"))
                .when(moduleService).assertEnabled(42L, "JEWELLERY");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(residentPrincipal, null, List.of()));
        assertThrows(ModuleNotEnabledException.class,
                () -> aspect.checkModule(jp, moduleRequired("JEWELLERY", true)));
    }

    @Test
    @DisplayName("Phase 8: TripSearchAdapter handles null communityId without NPE")
    void tripSearchAdapter_handlesNullCommunity() {
        TripRepository repo = mock(TripRepository.class);
        when(repo.findAllByOrderByCreatedAtDesc()).thenReturn(List.of());
        TripSearchAdapter adapter = new TripSearchAdapter(repo);
        assertTrue(adapter.fetchAll(null).isEmpty());
    }

    @Test
    @DisplayName("Phase 1: buildAuthResponse strips society-only permissions and defaults userType=Member for standalone users")
    void authResponse_stripsSocietyPermissionsForStandaloneUser() {
        AuthServiceImpl authService = mock(AuthServiceImpl.class, CALLS_REAL_METHODS);
        RolePermissionService rolePermService = mock(RolePermissionService.class);
        JwtTokenProvider jwtProvider = mock(JwtTokenProvider.class);
        ReflectionTestUtils.setField(authService, "rolePermissionService", rolePermService);
        ReflectionTestUtils.setField(authService, "jwtTokenProvider", jwtProvider);

        AppUser standalone = new AppUser();
        standalone.setId(245L);
        standalone.setFullName("Standalone User");
        standalone.setEmail("open@mana.test");
        standalone.setRole("USER");
        standalone.setCommunity(null);
        standalone.setOccupancyStatus(null);
        standalone.setResidentType("Non-Resident");

        when(rolePermService.getEffectivePermissionsForUser(standalone)).thenReturn(List.of(
                "View Visitors", "View Amenities", "View Notices", "View Tickets",
                "View Polls", "Vote Poll", "View Feed", "Comment on Post",
                "View Events", "Register Event", "View Marketplace"
        ));
        when(jwtProvider.generateTokenForContext(eq(standalone), isNull(), isNull(), isNull(), anyList(), anyList()))
                .thenReturn("jwt-access");
        when(jwtProvider.generateRefreshTokenForContext(eq(standalone), isNull(), isNull(), isNull(), anyList()))
                .thenReturn("jwt-refresh");

        AuthResponse resp = ReflectionTestUtils.invokeMethod(authService, "buildAuthResponse", standalone, "ok", null);
        assertNotNull(resp);
        assertEquals("Member", resp.getUserType());
        assertEquals(List.of("View Events", "Register Event", "View Marketplace"), resp.getPermissions());
    }
}
