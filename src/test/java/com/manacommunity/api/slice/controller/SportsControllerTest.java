package com.manacommunity.api.slice.controller;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.service.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.controller.*;

import com.manacommunity.api.sports.controller.SportsController;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.repository.SportsPlayerCategoryRepository;
import com.manacommunity.api.sports.repository.SportsMetaRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.service.SportsEventCsvImportService;
import com.manacommunity.api.sports.service.SportsEventService;
import com.manacommunity.api.sports.service.SportsTournamentService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.support.WithMockUserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.access.AccessDeniedException;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.springframework.http.MediaType;

import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_SPORTS_MAIN;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MAIN;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MENU;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(SportsController.class)
@DisplayName("SportsController")
class SportsControllerTest extends BaseWebMvcTest {

    @MockitoBean SportsEventService         eventService;
    @MockitoBean SportsMetaRepository        sportMetaRepo;
    @MockitoBean SportsPlayerCategoryRepository   categoryRepo;
    @MockitoBean LoggedInUserService        loggedInUserService;
    @MockitoBean SportsTournamentService          tournamentService;
    @MockitoBean PermissionCheckService     permissionCheckService;
    @MockitoBean SportsEventCsvImportService csvImportService;
    @MockitoBean com.manacommunity.api.sports.repository.SportsEventRegistrationRepository registrationRepo;
    @MockitoBean com.manacommunity.api.user.repository.FamilyMemberRepository familyMemberRepository;
    @MockitoBean SportsEventPhaseService phaseService;

    // ── GET /api/sports/meta ──────────────────────────────────────────

    @Nested
    @DisplayName("GET /api/sports/meta")
    class GetMeta {

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("authorized user gets 200 with sport list")
        void authorized_returns200() throws Exception {
            SportsMeta badminton = new SportsMeta();
            badminton.setId(1L);
            badminton.setName("Badminton");

            AppUser mockUser = AppUser.builder().id(1L).build();
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_MAIN), eq(VIEW_SPORTS_MENU));
            when(loggedInUserService.resolveContext(any()))
                    .thenReturn(new LoggedInUserService.ResolvedUser(mockUser, true, 100L));
            when(sportMetaRepo.findByActiveTrue()).thenReturn(List.of(badminton));

            mockMvc.perform(get("/api/sports/meta"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=300")))
                    .andExpect(jsonPath("$[0].name").value("Badminton"));
        }

        @Test
        @WithMockUserPrincipal(role = "MEMBER")
        @DisplayName("missing permission returns 403")
        void forbidden_returns403() throws Exception {
            doThrow(new AccessDeniedException("Insufficient permissions"))
                    .when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_MAIN), eq(VIEW_SPORTS_MENU));

            mockMvc.perform(get("/api/sports/meta"))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("unauthenticated request returns 401 or 403")
        void unauthenticated_returns4xx() throws Exception {
            mockMvc.perform(get("/api/sports/meta"))
                    .andExpect(status().is4xxClientError());
        }
    }

    // ── POST /api/sports/meta ─────────────────────────────────────────

    @Nested
    @DisplayName("POST /api/sports/meta")
    class CreateSport {

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("successfully creates sport when name is unique, returns 201")
        void createSport_newSport_returns201() throws Exception {
            AppUser mockUser = AppUser.builder().id(1L).build();
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(CREATE_EDIT_SPORTS_MAIN));
            when(loggedInUserService.resolveContext(any()))
                    .thenReturn(new LoggedInUserService.ResolvedUser(mockUser, false, 2L));
            when(sportMetaRepo.findByNameAndCommunity(eq("Skating"), eq(2L)))
                    .thenReturn(Optional.empty());
            when(sportMetaRepo.save(any(SportsMeta.class))).thenAnswer(inv -> {
                SportsMeta s = inv.getArgument(0);
                s.setId(101L);
                return s;
            });

            mockMvc.perform(post("/api/sports/meta")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "name": "Skating",
                                      "icon": "🏆",
                                      "iconUrl": "data:image/jpeg;base64,samplebase64",
                                      "formats": ["SINGLES"],
                                      "active": true
                                    }
                                    """))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(101))
                    .andExpect(jsonPath("$.name").value("Skating"))
                    .andExpect(jsonPath("$.iconUrl").value("data:image/jpeg;base64,samplebase64"));
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("reactivates and updates existing sport if already present in scope, returns 200 without 409 conflict")
        void createSport_existingInactiveSport_reactivatesAndReturns200() throws Exception {
            AppUser mockUser = AppUser.builder().id(1L).build();
            SportsMeta existingInactive = SportsMeta.builder()
                    .id(55L)
                    .name("Skating")
                    .active(false)
                    .communityId(2L)
                    .build();

            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(CREATE_EDIT_SPORTS_MAIN));
            when(loggedInUserService.resolveContext(any()))
                    .thenReturn(new LoggedInUserService.ResolvedUser(mockUser, false, 2L));
            when(sportMetaRepo.findByNameAndCommunity(eq("Skating"), eq(2L)))
                    .thenReturn(Optional.of(existingInactive));
            when(sportMetaRepo.save(any(SportsMeta.class))).thenAnswer(inv -> inv.getArgument(0));

            mockMvc.perform(post("/api/sports/meta")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "name": "Skating",
                                      "icon": "🏆",
                                      "iconUrl": "data:image/jpeg;base64,samplebase64",
                                      "formats": ["SINGLES"],
                                      "active": true
                                    }
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(55))
                    .andExpect(jsonPath("$.name").value("Skating"))
                    .andExpect(jsonPath("$.active").value(true))
                    .andExpect(jsonPath("$.iconUrl").value("data:image/jpeg;base64,samplebase64"));
        }
    }

    // ── GET /api/sports/events/{id} ───────────────────────────────────

    @Nested
    @DisplayName("GET /api/sports/events/{id}")
    class GetEventById {

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("returns 200 when event exists")
        void eventExists_returns200() throws Exception {
            SportsEvent event = SportsEvent.builder()
                    .id(10L)
                    .name("Badminton Singles")
                    .build();

            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_MAIN));
            when(eventService.getEventById(10L)).thenReturn(event);

            mockMvc.perform(get("/api/sports/events/10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(10))
                    .andExpect(jsonPath("$.name").value("Badminton Singles"));
        }
    }

    // ── POST /api/sports/events ───────────────────────────────────────

    @Nested
    @DisplayName("POST /api/sports/events")
    class CreateSportsEvent {

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("successfully creates event when format is provided as a JSON array (e.g. [\"TEAM\"])")
        void createEvent_withArrayFormat_returns201() throws Exception {
            SportsEvent created = SportsEvent.builder()
                    .id(50L)
                    .name("Inter-Community Cricket")
                    .build();

            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(CREATE_EDIT_SPORTS_MAIN));
            AppUser mockUser = AppUser.builder().id(1L).build();
            when(loggedInUserService.resolveContext(any()))
                    .thenReturn(new LoggedInUserService.ResolvedUser(mockUser, true, 100L));
            when(eventService.createEvent(any(), any())).thenReturn(created);

            String requestBody = """
                {
                    "name": "Inter-Community Cricket",
                    "sportId": 1,
                    "communityId": 100,
                    "eventDateStart": "2026-10-01",
                    "eventDateEnd": "2026-10-07",
                    "format": ["TEAM"]
                }
                """;

            mockMvc.perform(post("/api/sports/events")
                            .with(csrf())
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(50))
                    .andExpect(jsonPath("$.name").value("Inter-Community Cricket"));
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("successfully creates event when format is provided as legacy string (e.g. \"SINGLES\")")
        void createEvent_withStringFormat_returns201() throws Exception {
            SportsEvent created = SportsEvent.builder()
                    .id(51L)
                    .name("Open Badminton Singles")
                    .build();

            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(CREATE_EDIT_SPORTS_MAIN));
            AppUser mockUser = AppUser.builder().id(1L).build();
            when(loggedInUserService.resolveContext(any()))
                    .thenReturn(new LoggedInUserService.ResolvedUser(mockUser, true, 100L));
            when(eventService.createEvent(any(), any())).thenReturn(created);

            String requestBody = """
                {
                    "name": "Open Badminton Singles",
                    "sportId": 2,
                    "communityId": 100,
                    "eventDateStart": "2026-10-01",
                    "eventDateEnd": "2026-10-07",
                    "format": "SINGLES"
                }
                """;

            mockMvc.perform(post("/api/sports/events")
                            .with(csrf())
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(51))
                    .andExpect(jsonPath("$.name").value("Open Badminton Singles"));
        }
    }

    // ── PUT /api/sports/events/{id} ───────────────────────────────────

    @Nested
    @DisplayName("PUT /api/sports/events/{id}")
    class UpdateSportsEvent {

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("successfully updates event when format is array (e.g. [\"SINGLES\"])")
        void updateEvent_withArrayFormat_returns200() throws Exception {
            SportsEvent updated = SportsEvent.builder()
                    .id(2L)
                    .name("Updated Badminton Singles")
                    .build();

            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(CREATE_EDIT_SPORTS_MAIN));
            AppUser mockUser = AppUser.builder().id(1L).build();
            when(loggedInUserService.resolveContext(any()))
                    .thenReturn(new LoggedInUserService.ResolvedUser(mockUser, true, 100L));
            when(eventService.updateEvent(eq(2L), any())).thenReturn(updated);

            String requestBody = """
                {
                    "name": "Updated Badminton Singles",
                    "sportId": 1,
                    "communityId": 100,
                    "eventDateStart": "2026-10-01",
                    "eventDateEnd": "2026-10-07",
                    "format": ["SINGLES"]
                }
                """;

            mockMvc.perform(put("/api/sports/events/2")
                            .with(csrf())
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(2))
                    .andExpect(jsonPath("$.name").value("Updated Badminton Singles"));
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("successfully updates event when format is array of multiple formats")
        void updateEvent_withMultipleFormats_returns200() throws Exception {
            SportsEvent updated = SportsEvent.builder()
                    .id(2L)
                    .name("Updated Badminton Championship")
                    .build();

            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(CREATE_EDIT_SPORTS_MAIN));
            AppUser mockUser = AppUser.builder().id(1L).build();
            when(loggedInUserService.resolveContext(any()))
                    .thenReturn(new LoggedInUserService.ResolvedUser(mockUser, true, 100L));
            when(eventService.updateEvent(eq(2L), any())).thenReturn(updated);

            String requestBody = """
                {
                    "name": "Updated Badminton Championship",
                    "sportId": 1,
                    "communityId": 100,
                    "eventDateStart": "2026-10-01",
                    "eventDateEnd": "2026-10-07",
                    "format": ["SINGLES", "DOUBLES"]
                }
                """;

            mockMvc.perform(put("/api/sports/events/2")
                            .with(csrf())
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(2))
                    .andExpect(jsonPath("$.name").value("Updated Badminton Championship"));
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("successfully updates event when format is legacy string")
        void updateEvent_withStringFormat_returns200() throws Exception {
            SportsEvent updated = SportsEvent.builder()
                    .id(2L)
                    .name("Updated Badminton Singles String")
                    .build();

            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(CREATE_EDIT_SPORTS_MAIN));
            AppUser mockUser = AppUser.builder().id(1L).build();
            when(loggedInUserService.resolveContext(any()))
                    .thenReturn(new LoggedInUserService.ResolvedUser(mockUser, true, 100L));
            when(eventService.updateEvent(eq(2L), any())).thenReturn(updated);

            String requestBody = """
                {
                    "name": "Updated Badminton Singles String",
                    "sportId": 1,
                    "communityId": 100,
                    "eventDateStart": "2026-10-01",
                    "eventDateEnd": "2026-10-07",
                    "format": "SINGLES"
                }
                """;

            mockMvc.perform(put("/api/sports/events/2")
                            .with(csrf())
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content(requestBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(2))
                    .andExpect(jsonPath("$.name").value("Updated Badminton Singles String"));
        }
    }

    @Nested
    @DisplayName("GET /api/sports/tournaments/{id} and summary all-registrations")
    class MultiRegisterOptimizationTests {

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("GET tournament batches active registration counts and omits redundant parent blobs on child events")
        void getTournamentById_batchesCountsAndTrimsChildPayload() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_MAIN), eq(VIEW_SPORTS_MENU));

            SportsEvent child1 = SportsEvent.builder()
                    .id(10L)
                    .name("Badminton Singles")
                    .description("Very long shared description")
                    .bannerImage("https://cdn.example.com/banner.png")
                    .build();
            SportsEvent child2 = SportsEvent.builder()
                    .id(11L)
                    .name("Table Tennis Singles")
                    .description("Very long shared description")
                    .bannerImage("https://cdn.example.com/banner.png")
                    .build();
            SportsTournament tournament = SportsTournament.builder()
                    .id(6L)
                    .name("Annual Sports Fest")
                    .description("Very long shared description")
                    .bannerImage("https://cdn.example.com/banner.png")
                    .sportsEvents(List.of(child1, child2))
                    .build();

            when(tournamentService.getTournamentById(6L)).thenReturn(tournament);
            when(registrationRepo.countActiveByEventIdIn(List.of(10L, 11L)))
                    .thenReturn(List.of(new Object[]{10L, 7L}, new Object[]{11L, 3L}));

            mockMvc.perform(get("/api/sports/tournaments/6"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(6))
                    .andExpect(jsonPath("$.description").value("Very long shared description"))
                    .andExpect(jsonPath("$.sportsEvents[0].registeredCount").value(7))
                    .andExpect(jsonPath("$.sportsEvents[1].registeredCount").value(3))
                    .andExpect(jsonPath("$.sportsEvents[0].description").doesNotExist())
                    .andExpect(jsonPath("$.sportsEvents[0].bannerImage").doesNotExist());

            verify(registrationRepo, times(1)).countActiveByEventIdIn(List.of(10L, 11L));
            verify(registrationRepo, never()).countActiveByEventId(anyLong());
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("GET all-registrations with participantUserId and summary=true omits PII fields")
        void getAllTournamentRegistrations_summaryOmitsPiiAndFiltersParticipant() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), any(String[].class));

            AppUser user = AppUser.builder()
                    .id(42L)
                    .fullName("Asha Rao")
                    .email("asha@example.com")
                    .phone("9876543210")
                    .block("A")
                    .flatNo("101")
                    .build();
            SportsEvent event = SportsEvent.builder().id(10L).name("Badminton Singles").build();
            SportsEventRegistration reg = SportsEventRegistration.builder()
                    .id(501L)
                    .event(event)
                    .user(user)
                    .playerName("Asha Rao")
                    .email("asha@example.com")
                    .phone("9876543210")
                    .flatNumber("A-101")
                    .status(SportsEventRegistration.RegistrationStatus.CONFIRMED)
                    .build();

            when(eventService.getTournamentAllRegistrations(6L, 42L)).thenReturn(List.of(reg));

            mockMvc.perform(get("/api/sports/tournaments/6/all-registrations")
                            .param("participantUserId", "42")
                            .param("summary", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].id").value(501))
                    .andExpect(jsonPath("$[0].playerName").value("Asha Rao"))
                    .andExpect(jsonPath("$[0].user.id").value(42))
                    .andExpect(jsonPath("$[0].email").doesNotExist())
                    .andExpect(jsonPath("$[0].phone").doesNotExist())
                    .andExpect(jsonPath("$[0].flatNumber").doesNotExist())
                    .andExpect(jsonPath("$[0].user.email").doesNotExist())
                    .andExpect(jsonPath("$[0].user.phone").doesNotExist());

            verify(eventService).getTournamentAllRegistrations(6L, 42L);
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("returns profilePicUrl for self and family member registrations without leaking parent photo")
        void eventRegistrations_returnsSelfAndFamilyMemberPhotos() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), any(String[].class));

            AppUser parent = AppUser.builder()
                    .id(42L)
                    .fullName("Asha Rao")
                    .profilePicUrl("/api/media/asha-pic/download")
                    .build();
            com.manacommunity.api.user.model.FamilyMember childWithPhoto = com.manacommunity.api.user.model.FamilyMember.builder()
                    .id(77L)
                    .user(parent)
                    .name("Diya Rao")
                    .relation("Daughter")
                    .avatar("/api/media/diya-pic/download")
                    .build();
            com.manacommunity.api.user.model.FamilyMember childWithEmoji = com.manacommunity.api.user.model.FamilyMember.builder()
                    .id(78L)
                    .user(parent)
                    .name("Rohan Rao")
                    .relation("Son")
                    .avatar("👦")
                    .build();

            SportsEvent event = SportsEvent.builder().id(10L).name("Cricket League").build();
            SportsEventRegistration selfReg = SportsEventRegistration.builder()
                    .id(501L).event(event).user(parent).playerName("Asha Rao").relation("Self")
                    .status(SportsEventRegistration.RegistrationStatus.CONFIRMED).build();
            SportsEventRegistration familyPhotoReg = SportsEventRegistration.builder()
                    .id(502L).event(event).user(parent).familyMember(childWithPhoto).playerName("Diya Rao").relation("Daughter")
                    .status(SportsEventRegistration.RegistrationStatus.CONFIRMED).build();
            SportsEventRegistration familyEmojiReg = SportsEventRegistration.builder()
                    .id(503L).event(event).user(parent).familyMember(childWithEmoji).playerName("Rohan Rao").relation("Son")
                    .status(SportsEventRegistration.RegistrationStatus.CONFIRMED).build();

            when(eventService.getEventRegistrations(10L)).thenReturn(List.of(selfReg, familyPhotoReg, familyEmojiReg));

            mockMvc.perform(get("/api/sports/events/10/registrations"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].profilePicUrl").value("/api/media/asha-pic/download"))
                    .andExpect(jsonPath("$[0].user.profilePicUrl").value("/api/media/asha-pic/download"))
                    .andExpect(jsonPath("$[1].profilePicUrl").value("/api/media/diya-pic/download"))
                    .andExpect(jsonPath("$[1].familyMember.photoUrl").value("/api/media/diya-pic/download"))
                    .andExpect(jsonPath("$[2].profilePicUrl").doesNotExist())
                    .andExpect(jsonPath("$[2].familyMember.photoUrl").doesNotExist());
        }
    }
}
