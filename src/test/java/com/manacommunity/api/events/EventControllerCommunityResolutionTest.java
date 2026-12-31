package com.manacommunity.api.events;

import com.manacommunity.api.events.controller.EventController;
import com.manacommunity.api.events.dto.EventRequest;
import com.manacommunity.api.events.dto.EventResponse;
import com.manacommunity.api.events.service.EventService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("EventController active community resolution")
class EventControllerCommunityResolutionTest {

    @Test
    @DisplayName("create() uses principal.getCommunityId() when admin acts inside another authorized community")
    void createUsesPrincipalActiveCommunity() {
        EventService eventService = mock(EventService.class);
        LoggedInUserService loggedInUserService = mock(LoggedInUserService.class);
        CommunityRepository communityRepository = mock(CommunityRepository.class);

        Community homeCommunity = Community.builder().id(1L).name("GENERAL").build();
        Community activeCommunity = Community.builder().id(2L).name("Lakshmi's Emperia").build();

        AppUser superAdmin = new AppUser();
        superAdmin.setId(10L);
        superAdmin.setEmail("admin@mana.test");
        superAdmin.setCommunity(homeCommunity);

        UserPrincipal principal = new UserPrincipal(
                10L, "admin@mana.test", "hash",
                List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")),
                superAdmin, 2L);

        EventRequest req = new EventRequest();
        EventResponse expected = EventResponse.builder().id(99L).title("Ganesh Mahotsav").build();

        when(loggedInUserService.resolve(principal)).thenReturn(superAdmin);
        when(communityRepository.findById(2L)).thenReturn(Optional.of(activeCommunity));
        when(eventService.create(eq(req), eq(superAdmin), eq(activeCommunity))).thenReturn(expected);

        EventController controller = new EventController(eventService, loggedInUserService, communityRepository);
        ResponseEntity<EventResponse> resp = controller.create(req, principal);

        assertEquals(HttpStatus.CREATED, resp.getStatusCode());
        assertEquals(99L, resp.getBody().getId());
        verify(eventService).create(req, superAdmin, activeCommunity);
    }

    @Test
    @DisplayName("create() reuses user.getCommunity() without extra lookup when matching principal")
    void createReusesHomeCommunityWhenMatching() {
        EventService eventService = mock(EventService.class);
        LoggedInUserService loggedInUserService = mock(LoggedInUserService.class);
        CommunityRepository communityRepository = mock(CommunityRepository.class);

        Community homeCommunity = Community.builder().id(2L).name("Lakshmi's Emperia").build();
        AppUser admin = new AppUser();
        admin.setId(11L);
        admin.setCommunity(homeCommunity);

        UserPrincipal principal = new UserPrincipal(
                11L, "comm2@mana.test", "hash",
                List.of(new SimpleGrantedAuthority("ROLE_COMMUNITY_ADMIN")),
                admin, 2L);

        EventRequest req = new EventRequest();
        EventResponse expected = EventResponse.builder().id(100L).build();
        when(loggedInUserService.resolve(principal)).thenReturn(admin);
        when(eventService.create(eq(req), eq(admin), eq(homeCommunity))).thenReturn(expected);

        EventController controller = new EventController(eventService, loggedInUserService, communityRepository);
        ResponseEntity<EventResponse> resp = controller.create(req, principal);

        assertEquals(HttpStatus.CREATED, resp.getStatusCode());
        verifyNoInteractions(communityRepository);
        verify(eventService).create(req, admin, homeCommunity);
    }

    @Test
    @DisplayName("register() forwards principal.getCommunityId() for active cross-community admin context")
    void registerUsesPrincipalActiveCommunity() {
        EventService eventService = mock(EventService.class);
        LoggedInUserService loggedInUserService = mock(LoggedInUserService.class);
        CommunityRepository communityRepository = mock(CommunityRepository.class);

        Community homeCommunity = Community.builder().id(9L).name("GENERAL").build();
        AppUser superAdmin = new AppUser();
        superAdmin.setId(10L);
        superAdmin.setCommunity(homeCommunity);

        UserPrincipal principal = new UserPrincipal(
                10L, "admin@mana.test", "hash",
                List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")),
                superAdmin, 2L);

        EventResponse expected = EventResponse.builder().id(55L).title("Ganesh Mahotsav").build();
        when(loggedInUserService.resolve(principal)).thenReturn(superAdmin);
        when(eventService.register(eq(55L), eq(superAdmin), isNull(), eq(2L))).thenReturn(expected);

        EventController controller = new EventController(eventService, loggedInUserService, communityRepository);
        ResponseEntity<EventResponse> resp = controller.register(55L, null, principal);

        assertEquals(HttpStatus.OK, resp.getStatusCode());
        assertEquals(55L, resp.getBody().getId());
        verify(eventService).register(55L, superAdmin, null, 2L);
    }
}
