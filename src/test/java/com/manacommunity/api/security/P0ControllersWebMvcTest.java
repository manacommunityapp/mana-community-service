package com.manacommunity.api.security;

import com.manacommunity.api.events.controller.EventVenueController;
import com.manacommunity.api.events.service.EventVenueService;
import com.manacommunity.api.health.controller.HealthDirectoryApiController;
import com.manacommunity.api.health.service.HealthDomainService;
import com.manacommunity.api.helpdesk.controller.HelpdeskController;
import com.manacommunity.api.helpdesk.controller.TicketController;
import com.manacommunity.api.helpdesk.dto.TicketResponse;
import com.manacommunity.api.helpdesk.repository.TicketSlaRuleRepository;
import com.manacommunity.api.helpdesk.service.TicketService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.noticeboard.controller.NoticeController;
import com.manacommunity.api.noticeboard.service.NoticeService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.serviceplatform.service.WorkOrderService;
import com.manacommunity.api.sports.controller.SportsVenueController;
import com.manacommunity.api.sports.service.SportsVenueService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.support.WithMockUserPrincipal;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        EventVenueController.class,
        SportsVenueController.class,
        HelpdeskController.class,
        TicketController.class,
        NoticeController.class,
        HealthDirectoryApiController.class
})
class P0ControllersWebMvcTest extends BaseWebMvcTest {

    @MockitoBean private EventVenueService eventVenueService;
    @MockitoBean private SportsVenueService sportsVenueService;
    @MockitoBean private TicketService ticketService;
    @MockitoBean private WorkOrderService workOrderService;
    @MockitoBean private TicketSlaRuleRepository slaRuleRepository;
    @MockitoBean private NoticeService noticeService;
    @MockitoBean private HealthDomainService healthDomainService;
    @MockitoBean private LoggedInUserService loggedInUserService;
    @MockitoBean private PermissionCheckService permissionCheckService;

    private AppUser mockUser(long userId, long communityId) {
        Community c = new Community();
        c.setId(communityId);
        AppUser u = new AppUser();
        u.setId(userId);
        u.setFullName("Resident " + userId);
        u.setCommunity(c);
        return u;
    }

    @Test
    @WithMockUserPrincipal(id = 42L, role = "USER")
    void eventAndSportsVenues_routeIndependentlyWithoutAmbiguousMapping() throws Exception {
        when(eventVenueService.getVenues(any(), any())).thenReturn(List.of());
        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(mockUser(42L, 1L));
        when(sportsVenueService.getVenuesByCommunityId(1L)).thenReturn(List.of());

        mockMvc.perform(get("/api/events/venues"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/venues"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUserPrincipal(id = 42L, role = "USER")
    void helpdeskTicketAndNoticeControllers_bindUserPrincipalWithoutNullPointer() throws Exception {
        AppUser user = mockUser(42L, 1L);
        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(user);
        when(ticketService.getMyTickets(eq(42L), any())).thenReturn(new PageImpl<TicketResponse>(List.of()));
        when(ticketService.getMyTickets(42L)).thenReturn(List.of());
        when(noticeService.getActiveNotices(eq(1L), any(), eq(user))).thenReturn(List.of());

        mockMvc.perform(get("/api/helpdesk/my"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/helpdesk/tickets/my"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/notices"))
                .andExpect(status().isOk());
    }
}
