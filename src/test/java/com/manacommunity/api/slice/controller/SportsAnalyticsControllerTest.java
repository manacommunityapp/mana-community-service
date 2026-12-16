package com.manacommunity.api.slice.controller;
import com.manacommunity.api.sports.dto.SportsAnalyticsResponse.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.service.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.controller.*;

import com.manacommunity.api.sports.controller.SportsAnalyticsController;
import com.manacommunity.api.sports.dto.SportsAnalyticsResponse;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.service.SportsAnalyticsService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.support.WithMockUserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_ANALYTICS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(SportsAnalyticsController.class)
@DisplayName("SportsAnalyticsController")
class SportsAnalyticsControllerTest extends BaseWebMvcTest {

    @MockitoBean SportsAnalyticsService analyticsService;
    @MockitoBean LoggedInUserService loggedInUserService;
    @MockitoBean PermissionCheckService permissionCheckService;

    private SportsAnalyticsResponse createMockResponse() {
        OverviewMetrics overview = new OverviewMetrics(5, 2, 10, 4, 50, 40, 10, 35, 3);
        SportParticipationMetric sportMetric = new SportParticipationMetric(1L, "Badminton", "🏸", 4, 30, 25);
        RegistrationStatusMetric statusMetric = new RegistrationStatusMetric("CONFIRMED", 40L, 80.0);
        GenderBreakdown genderBreakdown = new GenderBreakdown(25, 15, 0, 62.5, 37.5);
        AgeGroupBreakdown ageBreakdown = new AgeGroupBreakdown(10, 15, 15, 0);
        TournamentMetric tournamentMetric = new TournamentMetric(1L, "Summer Cup", "LIVE", 32, 28, 25, 78.1);
        VenueUtilizationMetric venueMetric = new VenueUtilizationMetric(1L, "Main Court", 6L, 2L);
        AuctionAnalytics auctionSummary = new AuctionAnalytics(1, 4, 24, 100000L, 85000L);

        return new SportsAnalyticsResponse(
                overview,
                List.of(sportMetric),
                List.of(statusMetric),
                genderBreakdown,
                ageBreakdown,
                List.of(tournamentMetric),
                List.of(venueMetric),
                auctionSummary
        );
    }

    @Nested
    @DisplayName("GET /api/sports/analytics")
    class GetAnalytics {

        @Test
        @WithMockUserPrincipal(role = "SPORTS_ADMIN")
        @DisplayName("sports admin with VIEW_SPORTS_ANALYTICS gets 200 with complete analytics")
        void sportsAdmin_authorized_returns200() throws Exception {
            SportsAnalyticsResponse response = createMockResponse();
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));
            when(analyticsService.getAnalytics(any(), any())).thenReturn(response);

            mockMvc.perform(get("/api/sports/analytics"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.overview.totalTournaments").value(5))
                    .andExpect(jsonPath("$.overview.totalRegistrations").value(50))
                    .andExpect(jsonPath("$.sportParticipation[0].sportName").value("Badminton"))
                    .andExpect(jsonPath("$.auctionSummary.totalAuctionTeams").value(4));
        }

        @Test
        @WithMockUserPrincipal(role = "MEMBER")
        @DisplayName("unauthorized role without permission receives 403 Forbidden")
        void unauthorizedMember_returns403() throws Exception {
            doThrow(new AccessDeniedException("Access Denied"))
                    .when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));

            mockMvc.perform(get("/api/sports/analytics"))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("GET /api/sports/analytics/overview")
    class GetOverview {

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("admin receives 200 with lean overview metrics")
        void admin_authorized_returnsOverview() throws Exception {
            SportsAnalyticsResponse response = createMockResponse();
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));
            when(analyticsService.getAnalytics(any(), any())).thenReturn(response);

            mockMvc.perform(get("/api/sports/analytics/overview"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalTournaments").value(5))
                    .andExpect(jsonPath("$.activeEvents").value(4))
                    .andExpect(jsonPath("$.uniqueParticipants").value(35));
        }
    }

    private AnalyticsSummaryPayload createMockSummary() {
        RegistrationAggregates aggregates = new RegistrationAggregates(
                50L,
                40L,
                10L,
                35L,
                List.of(new RegistrationStatusMetric("CONFIRMED", 40L, 80.0)),
                List.of(new DemographicCount("MALE", 30)),
                List.of(new DemographicCount("19-44", 25)),
                List.of(new DemographicCount("A-101", 4)),
                List.of(new SportRegistrationSummary(1L, "Badminton", "🏸", 4, 30, 25)),
                List.of(new TournamentRegistrationSummary(1L, "Summer Cup", "LIVE",
                        "2026-01-01", "2026-02-01", 4, 28, 25, 3, 20, List.of("Badminton"))),
                List.of(new EventRegistrationSummary(11L, "Singles", 1L, "Badminton",
                        "REGISTRATION_OPEN", 8, 7, 1)),
                List.of(new RegistrationTrendPoint("2026-01", 12, 10)),
                List.of(new EventPartnerSummary(11L, 4, 1, 2, 0)));
        return new AnalyticsSummaryPayload(aggregates, 10, 5, "2026-12-16T00:00:00Z");
    }

    private RegistrationPage createMockRegistrationPage() {
        RegistrationPageRow item = new RegistrationPageRow(
                1L, 11L, "Singles", "Badminton", 1L, "Summer Cup", 2L, null, "Asha Rao", "FEMALE",
                29, "Open", "A-101", "Self", "PLAYER", "CONFIRMED", "2026-01-01T10:00", null, false, null);
        return new RegistrationPage(List.of(item), PageMeta.of(2, 25, 51));
    }

    @Nested
    @DisplayName("GET /api/sports/analytics/summary")
    class GetSummary {

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("admin receives aggregate-only summary without registration rows")
        void admin_authorized_returnsSummary() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));
            when(analyticsService.getAnalyticsSummary(any(), any(), any(), any(), any(), any()))
                    .thenReturn(createMockSummary());

            mockMvc.perform(get("/api/sports/analytics/summary")
                            .param("sport", "Badminton")
                            .param("year", "2026")
                            .param("timeRange", "THIS_YEAR"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalEvents").value(10))
                    .andExpect(jsonPath("$.totalTournaments").value(5))
                    .andExpect(jsonPath("$.registrationAggregates.totalRegistrations").value(50))
                    .andExpect(jsonPath("$.registrationAggregates.uniqueParticipants").value(35))
                    .andExpect(jsonPath("$.registrationAggregates.tournaments[0].registeredUsers").value(20))
                    .andExpect(jsonPath("$.registrationAggregates.events[0].registered").value(8))
                    .andExpect(jsonPath("$.registrationAggregates.monthlyTrend[0].players").value(10))
                    .andExpect(jsonPath("$.registrationAggregates.partnerByEvent[0].matched").value(4))
                    .andExpect(jsonPath("$.registrationAggregates.partnerByEvent[0].unmatched").value(2));
        }

        @Test
        @WithMockUserPrincipal(role = "MEMBER")
        @DisplayName("member without permission receives 403")
        void unauthorized_returns403() throws Exception {
            doThrow(new AccessDeniedException("Access Denied"))
                    .when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));

            mockMvc.perform(get("/api/sports/analytics/summary"))
                    .andExpect(status().isForbidden());
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("unsupported time range receives 400")
        void invalidTimeRange_returns400() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));

            mockMvc.perform(get("/api/sports/analytics/summary").param("timeRange", "YESTERDAY"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("GET /api/sports/analytics/registrations")
    class GetRegistrationPage {

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("admin receives a server-paginated registrations page")
        void admin_authorized_returnsPage() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));
            when(analyticsService.getRegistrationPage(any(), any(), any())).thenReturn(createMockRegistrationPage());

            mockMvc.perform(get("/api/sports/analytics/registrations")
                            .param("page", "2")
                            .param("size", "25")
                            .param("status", "CONFIRMED,PENDING")
                            .param("sport", "Badminton")
                            .param("q", "asha"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].participantName").value("Asha Rao"))
                    .andExpect(jsonPath("$.content[0].eventName").value("Singles"))
                    .andExpect(jsonPath("$.content[0].sport").value("Badminton"))
                    .andExpect(jsonPath("$.content[0].tournament").value("Summer Cup"))
                    .andExpect(jsonPath("$.meta.page").value(2))
                    .andExpect(jsonPath("$.meta.size").value(25))
                    .andExpect(jsonPath("$.meta.totalElements").value(51))
                    .andExpect(jsonPath("$.meta.totalPages").value(3))
                    .andExpect(jsonPath("$.meta.hasNext").value(true))
                    .andExpect(jsonPath("$.meta.hasPrevious").value(true));

            org.mockito.ArgumentCaptor<RegistrationPageQuery> captor =
                    org.mockito.ArgumentCaptor.forClass(RegistrationPageQuery.class);
            verify(analyticsService).getRegistrationPage(any(), any(), captor.capture());
            org.junit.jupiter.api.Assertions.assertEquals(List.of("CONFIRMED", "PENDING"), captor.getValue().statuses());
            org.junit.jupiter.api.Assertions.assertEquals(2, captor.getValue().page());
            org.junit.jupiter.api.Assertions.assertEquals("registeredAt", captor.getValue().sortBy());
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("active statuses are applied by default")
        void defaultStatuses_areActiveOnly() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));
            when(analyticsService.getRegistrationPage(any(), any(), any())).thenReturn(createMockRegistrationPage());

            mockMvc.perform(get("/api/sports/analytics/registrations"))
                    .andExpect(status().isOk());

            org.mockito.ArgumentCaptor<RegistrationPageQuery> captor =
                    org.mockito.ArgumentCaptor.forClass(RegistrationPageQuery.class);
            verify(analyticsService).getRegistrationPage(any(), any(), captor.capture());
            org.junit.jupiter.api.Assertions.assertEquals(
                    List.of("PENDING", "REGISTERED", "CONFIRMED"), captor.getValue().statuses());
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("page below one receives 400")
        void invalidPage_returns400() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));

            mockMvc.perform(get("/api/sports/analytics/registrations").param("page", "0"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("unsupported sort field receives 400")
        void invalidSortField_returns400() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));

            mockMvc.perform(get("/api/sports/analytics/registrations").param("sortBy", "password"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("unknown registration status receives 400")
        void invalidStatus_returns400() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));

            mockMvc.perform(get("/api/sports/analytics/registrations").param("status", "BLOCKED"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @WithMockUserPrincipal(role = "MEMBER")
        @DisplayName("member without permission receives 403")
        void unauthorized_returns403() throws Exception {
            doThrow(new AccessDeniedException("Access Denied"))
                    .when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));

            mockMvc.perform(get("/api/sports/analytics/registrations"))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("GET /api/sports/analytics/dashboard-data")
    class GetDashboardData {

        private SportsAnalyticsResponse.DashboardDataPayload payloadWithRegistration() {
            DashboardRegistrationItem item = new DashboardRegistrationItem(
                    1L, 11L, 2L, null, "Asha Rao", "FEMALE", 29, "Open", "A-101", "Self",
                    "PLAYER", "CONFIRMED", "2026-01-01T10:00", null, false, null);
            return new SportsAnalyticsResponse.DashboardDataPayload(
                    List.of(), List.of(), List.of(item), List.of(), List.of(), List.of(), List.of(),
                    List.of(), List.of());
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("registrations are included by default for legacy clients")
        void default_includesRegistrations() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));
            when(analyticsService.getDashboardData(any(), any(), eq(true))).thenReturn(payloadWithRegistration());

            mockMvc.perform(get("/api/sports/analytics/dashboard-data"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.registrations.length()").value(1));
        }

        @Test
        @WithMockUserPrincipal(role = "ADMIN")
        @DisplayName("includeRegistrations=false asks the service for a compact snapshot")
        void compact_flagForwarded() throws Exception {
            doNothing().when(permissionCheckService).requireAnyPermission(any(), eq(VIEW_SPORTS_ANALYTICS));
            when(analyticsService.getDashboardData(any(), any(), eq(false)))
                    .thenReturn(new SportsAnalyticsResponse.DashboardDataPayload(
                            List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                            List.of(), List.of()));

            mockMvc.perform(get("/api/sports/analytics/dashboard-data").param("includeRegistrations", "false"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.registrations.length()").value(0));

            verify(analyticsService).getDashboardData(any(), any(), eq(false));
        }
    }
}
