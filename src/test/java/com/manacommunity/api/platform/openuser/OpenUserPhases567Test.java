package com.manacommunity.api.platform.openuser;

import com.manacommunity.api.education.service.EducationAdminService;
import com.manacommunity.api.fresh.city.dto.ServiceabilityResolutionDto;
import com.manacommunity.api.fresh.city.service.FreshCityService;
import com.manacommunity.api.fresh.controller.FreshStorefrontController;
import com.manacommunity.api.fresh.fulfilment.service.FreshOrderRouterService;
import com.manacommunity.api.sportsops.entity.OpenPlayParticipant;
import com.manacommunity.api.sportsops.entity.OpenPlaySession;
import com.manacommunity.api.sportsops.repository.OpenPlayParticipantRepository;
import com.manacommunity.api.sportsops.repository.OpenPlaySessionRepository;
import com.manacommunity.api.sportsops.service.OpenPlayService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Open User Platform Phases 5, 6, and 7 unit tests")
class OpenUserPhases567Test {

    @Test
    @DisplayName("Phase 5: OpenPlayService.listPublicOpen filters OPEN sessions by sport and skill level")
    void openPlayPublicDiscovery_filtersCorrectly() {
        OpenPlaySessionRepository sessionRepo = mock(OpenPlaySessionRepository.class);
        OpenPlayParticipantRepository participantRepo = mock(OpenPlayParticipantRepository.class);
        OpenPlayService service = new OpenPlayService(sessionRepo, participantRepo);

        OpenPlaySession badminton = new OpenPlaySession();
        badminton.setId(1L);
        badminton.setCommunityId(10L);
        badminton.setSport("Badminton");
        badminton.setSkillLevel("Intermediate");
        badminton.setMaxPlayers(4);
        badminton.setAllowExternalPlayers(true);
        badminton.setStatus("OPEN");

        OpenPlaySession cricket = new OpenPlaySession();
        cricket.setId(2L);
        cricket.setCommunityId(10L);
        cricket.setSport("Cricket");
        cricket.setSkillLevel("Beginner");
        cricket.setMaxPlayers(12);
        cricket.setAllowExternalPlayers(false);
        cricket.setStatus("OPEN");

        when(sessionRepo.findByStatusOrderBySessionDateAscStartTimeAsc("OPEN"))
                .thenReturn(List.of(badminton, cricket));

        List<OpenPlaySession> result = service.listPublicOpen("badminton", "inter");
        assertEquals(1, result.size());
        assertEquals(1L, result.get(0).getId());

        // Society-only sessions never appear in public discovery
        assertTrue(service.listPublicOpen("cricket", null).isEmpty());

        // External player (communityId=null) can join allowExternalPlayers=true, rejected on false
        when(sessionRepo.findByIdForUpdate(1L)).thenReturn(java.util.Optional.of(badminton));
        when(participantRepo.countBySessionIdAndStatus(1L, "JOINED")).thenReturn(1);
        when(participantRepo.findBySessionIdAndUserId(1L, 88L)).thenReturn(java.util.Optional.empty());
        when(participantRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        OpenPlayParticipant joinedExt = service.join(null, 1L, 88L);
        assertEquals(88L, joinedExt.getUserId());
        assertTrue(Boolean.TRUE.equals(joinedExt.getIsExternal()));
        assertNotNull(joinedExt.getGatePassCode());
        assertTrue(joinedExt.getGatePassCode().startsWith("OP-"));
        assertNotNull(joinedExt.getGatePassExpiresAt());

        when(sessionRepo.findByIdForUpdate(2L)).thenReturn(java.util.Optional.of(cricket));
        assertThrows(IllegalArgumentException.class, () -> service.join(null, 2L, 88L));

        // maxExternalPlayers cap blocks additional external players while still allowing residents
        AppUserRepository userRepo = mock(AppUserRepository.class);
        ReflectionTestUtils.setField(service, "userRepository", userRepo);
        badminton.setMaxExternalPlayers(1);
        OpenPlayParticipant existingExt = new OpenPlayParticipant();
        existingExt.setSessionId(1L);
        existingExt.setUserId(77L);
        AppUser extUser = new AppUser();
        extUser.setId(77L);
        extUser.setCommunity(null);
        when(participantRepo.findBySessionId(1L)).thenReturn(List.of(existingExt));
        when(userRepo.findAllById(List.of(77L))).thenReturn(List.of(extUser));
        when(participantRepo.findBySessionIdAndUserId(1L, 99L)).thenReturn(java.util.Optional.empty());
        assertThrows(IllegalStateException.class, () -> service.join(null, 1L, 99L));
        // Resident of the host community (communityId=10) can still join within maxPlayers (no gate pass issued)
        OpenPlayParticipant joinedResident = service.join(10L, 1L, 99L);
        assertEquals(99L, joinedResident.getUserId());
        assertFalse(Boolean.TRUE.equals(joinedResident.getIsExternal()));
        assertNull(joinedResident.getGatePassCode());

        // Waitlist enqueue & auto-promotion on leave issues gate pass to promoted external player
        OpenPlayParticipant waitlisted = service.joinWaitlist(null, 1L, 120L);
        assertEquals("WAITLISTED", waitlisted.getStatus());
        assertEquals(1, waitlisted.getWaitlistPosition());
        assertNull(waitlisted.getGatePassCode());

        when(participantRepo.findBySessionIdAndUserId(1L, 77L)).thenReturn(java.util.Optional.of(existingExt));
        when(participantRepo.findBySessionIdAndStatusOrderByWaitlistPositionAsc(1L, "WAITLISTED"))
                .thenReturn(List.of(waitlisted));
        when(participantRepo.findBySessionId(1L)).thenReturn(List.of());
        OpenPlayParticipant promoted = service.leaveAndPromote(1L, 77L);
        assertNotNull(promoted);
        assertEquals(120L, promoted.getUserId());
        assertEquals("JOINED", promoted.getStatus());
        assertNull(promoted.getWaitlistPosition());
        assertNotNull(promoted.getGatePassCode());

        // Previously CANCELLED participant can rejoin cleanly without Duplicate / Already joined error
        OpenPlayParticipant cancelled = new OpenPlayParticipant();
        cancelled.setSessionId(1L);
        cancelled.setUserId(130L);
        cancelled.setStatus("CANCELLED");
        when(participantRepo.findBySessionIdAndUserId(1L, 130L)).thenReturn(java.util.Optional.of(cancelled));
        OpenPlayParticipant rejoined = service.join(10L, 1L, 130L);
        assertEquals("JOINED", rejoined.getStatus());
        assertNull(rejoined.getGatePassCode());
    }

    @Test
    @DisplayName("Phase 6: EducationAdminService.listPublicInstitutions returns non-PII verified schools with links")
    void publicSchoolDirectory_filtersAndExcludesPii() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EducationAdminService service = mock(EducationAdminService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "jdbc", jdbc);

        when(jdbc.queryForList(anyString())).thenReturn(List.of(
                Map.of("id", 10L, "code", "OAK-HYD", "name", "Oakwood School",
                        "institution_type", "SCHOOL", "board", "CBSE",
                        "address", "Miyapur, Hyderabad", "status", "VERIFIED"),
                Map.of("id", 11L, "code", "BLR-PUB", "name", "Garden High",
                        "institution_type", "SCHOOL", "board", "ICSE",
                        "address", "Whitefield, Bengaluru", "status", "VERIFIED")
        ));

        List<Map<String, Object>> hyd = service.listPublicInstitutions("hyderabad", "oak");
        assertEquals(1, hyd.size());
        assertEquals("OAK-HYD", hyd.get(0).get("code"));
        assertEquals("/education/school/OAK-HYD", hyd.get(0).get("micrositePath"));
        assertEquals("/education/apply/OAK-HYD", hyd.get(0).get("applyPath"));
        assertFalse(hyd.get(0).containsKey("contact_email"));
        assertFalse(hyd.get(0).containsKey("contact_phone"));
    }

    @Test
    @DisplayName("Phase 7: FreshStorefrontController resolves standalone catalog via postalCode zone without communityId")
    void freshCatalog_resolvesByPostalCodeZoneWithoutCommunity() {
        FreshOrderRouterService router = mock(FreshOrderRouterService.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        FreshCityService cityService = mock(FreshCityService.class);

        FreshStorefrontController controller = new FreshStorefrontController(router, userRepo);
        ReflectionTestUtils.setField(controller, "freshCityService", cityService);

        ServiceabilityResolutionDto serviceable = ServiceabilityResolutionDto.builder()
                .isServiceable(true).serviceZoneId(42L).postalCode("500049").build();
        when(cityService.resolveServiceability("500049", null, null, null)).thenReturn(serviceable);
        when(router.getUnifiedCatalogByZone(42L, null, null))
                .thenReturn(List.of(Map.of("id", 101L, "name", "Fresh Tomatoes")));

        List<Map<String, Object>> catalog = controller
                .getUnifiedCatalog(null, "500049", null, null, null, null, null)
                .getBody();
        assertNotNull(catalog);
        assertEquals(1, catalog.size());
        assertEquals("Fresh Tomatoes", catalog.get(0).get("name"));
        verify(router, never()).getUnifiedCatalog(anyLong(), any(), any());
    }

    @Test
    @DisplayName("Phase 7: FreshStorefrontController.checkout routes standalone buyer by postalCode and rejects empty location")
    void freshCheckout_routesStandaloneByPostalCodeAndRejectsMissingLocation() {
        FreshOrderRouterService router = mock(FreshOrderRouterService.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        FreshStorefrontController controller = new FreshStorefrontController(router, userRepo);

        AppUser standalone = new AppUser();
        standalone.setId(99L);
        standalone.setCommunity(null);
        com.manacommunity.api.user.security.UserPrincipal principal =
                new com.manacommunity.api.user.security.UserPrincipal(99L, "open@mana.test", "", List.of(), standalone);
        when(userRepo.findById(99L)).thenReturn(java.util.Optional.of(standalone));

        List<FreshOrderRouterService.RoutedCartItem> items = List.of(new FreshOrderRouterService.RoutedCartItem(101L, "SKU-1", 2));
        when(router.routeAndCheckoutByZone(eq(standalone), eq("500049"), isNull(), isNull(),
                eq(items), eq("Plot 42, Miyapur"), eq("MORNING"), eq("COD")))
                .thenReturn(Map.of("orderNumber", "FRSH-OPEN-1", "status", "CONFIRMED"));

        // Missing communityId AND missing postalCode/coords -> 400
        var bad = controller.checkout(new FreshStorefrontController.CheckoutRequest(
                null, items, "Plot 42, Miyapur", "MORNING", "COD", null, null, null), principal);
        assertEquals(400, bad.getStatusCode().value());

        // Standalone postalCode checkout succeeds without any communityId fallback
        var ok = controller.checkout(new FreshStorefrontController.CheckoutRequest(
                null, items, "Plot 42, Miyapur", "MORNING", "COD", "500049", null, null), principal);
        assertEquals(200, ok.getStatusCode().value());
        assertEquals("FRSH-OPEN-1", ok.getBody().get("orderNumber"));
        verify(router, never()).routeAndCheckout(any(), anyLong(), any(), any(), any(), any());
    }
}
