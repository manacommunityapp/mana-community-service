package com.manacommunity.api.platform.openuser;

import com.manacommunity.api.exception.ModuleNotEnabledException;
import com.manacommunity.api.module.ModuleRequired;
import com.manacommunity.api.module.ModuleRequiredAspect;
import com.manacommunity.api.search.adapter.TripSearchAdapter;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.trip.repository.TripRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.aspectj.lang.JoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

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
}
