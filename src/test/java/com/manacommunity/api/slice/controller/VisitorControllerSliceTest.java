package com.manacommunity.api.slice.controller;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.service.*;
import com.manacommunity.api.sports.scheduler.*;
import com.manacommunity.api.sports.controller.*;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.support.WithMockUserPrincipal;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.visitor.controller.VisitorPassController;
import com.manacommunity.api.visitor.dto.VisitorPassRequest;
import com.manacommunity.api.visitor.dto.VisitorPassResponse;
import com.manacommunity.api.visitor.service.VisitorPassService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(VisitorPassController.class)
@AutoConfigureMockMvc(addFilters = false)
@DisplayName("VisitorPassController Slice Tests")
class VisitorControllerSliceTest extends BaseWebMvcTest {

    @MockitoBean
    private VisitorPassService visitorPassService;

    @MockitoBean
    private com.manacommunity.api.visitor.service.VisitorCallService visitorCallService;

    @MockitoBean
    private LoggedInUserService loggedInUserService;

    @MockitoBean
    private com.manacommunity.api.sync.GateTabletService gateTabletService;

    @MockitoBean
    private com.manacommunity.api.privacy.PiiMaskingService piiMaskingService;

    private AppUser mockUser;
    private Community community;
    private VisitorPassResponse samplePass;

    @BeforeEach
    void setUp() {
        community = Community.builder().id(1L).name("Mana Society").build();
        mockUser = AppUser.builder().id(10L).fullName("Alice Resident").flatNo("A-1204").community(community).build();
        when(loggedInUserService.resolve(any())).thenReturn(mockUser);

        samplePass = VisitorPassResponse.builder()
                .id(1L)
                .passCode("MANA-7821")
                .visitorName("Suresh Verma")
                .visitorPhone("9876543210")
                .vehicleNumber("KA-01-MJ-9821")
                .purpose("Family Weekend Dinner")
                .passType("GUEST")
                .status("APPROVED")
                .flatNumber("A-1204")
                .communityId(1L)
                .residentId(10L)
                .build();
    }

    @Test
    @WithMockUserPrincipal(role = "MEMBER")
    @DisplayName("GET /api/visitors returns 200 with list of visitor passes")
    void getVisitors_returns200() throws Exception {
        when(visitorPassService.getCommunityPasses(1L)).thenReturn(List.of(samplePass));

        mockMvc.perform(get("/api/visitors").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].passCode").value("MANA-7821"))
                .andExpect(jsonPath("$[0].visitorName").value("Suresh Verma"));
    }

    @Test
    @WithMockUserPrincipal(role = "MEMBER")
    @DisplayName("POST /api/visitors/pre-approve creates an expected visitor and returns 201")
    void preApprove_returns201() throws Exception {
        VisitorPassRequest req = new VisitorPassRequest();
        req.setVisitorName("Suresh Verma");
        req.setVisitorPhone("9876543210");
        req.setVehicleNumber("KA-01-MJ-9821");
        req.setPassType("GUEST");
        req.setPurpose("Family Weekend Dinner");

        when(visitorPassService.create(any(), any(), any())).thenReturn(samplePass);

        mockMvc.perform(post("/api/visitors/pre-approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.passCode").value("MANA-7821"))
                .andExpect(jsonPath("$.visitorName").value("Suresh Verma"));
    }

    @Test
    @WithMockUserPrincipal(role = "MEMBER")
    @DisplayName("PUT /api/visitors/{id}/check-in records check-in and returns 200")
    void checkIn_returns200() throws Exception {
        samplePass.setStatus("CHECKED_IN");
        samplePass.setCheckedInAt("2026-09-29 10:00:00");

        when(visitorPassService.getById(1L)).thenReturn(samplePass);
        when(visitorPassService.checkIn(eq(1L), any(), any(), any())).thenReturn(samplePass);

        mockMvc.perform(put("/api/visitors/1/check-in?gate=Gate 1&guard=Guard Kumar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CHECKED_IN"));
    }

    @Test
    @WithMockUserPrincipal(role = "MEMBER")
    @DisplayName("Check-in records the tablet's assigned gate and the signed-in guard, not the names sent")
    void checkIn_usesAssignedGateAndSignedInGuard() throws Exception {
        when(visitorPassService.getById(1L)).thenReturn(samplePass);
        when(gateTabletService.resolveGate(any(), eq("tablet-b"), eq("Main Gate"))).thenReturn("North Gate");

        mockMvc.perform(put("/api/visitors/1/check-in?gate=Main Gate&guard=Someone Else")
                        .header("X-Gate-Device", "tablet-b"))
                .andExpect(status().isOk());

        org.mockito.Mockito.verify(visitorPassService).checkIn(1L, "North Gate", "Alice Resident", null);
    }

    @Test
    @WithMockUserPrincipal(role = "MEMBER")
    @DisplayName("PUT /api/visitors/{id}/check-out records departure and returns 200")
    void checkOut_returns200() throws Exception {
        samplePass.setStatus("CHECKED_OUT");
        samplePass.setCheckedOutAt("2026-09-29 12:00:00");

        when(visitorPassService.getById(1L)).thenReturn(samplePass);
        when(visitorPassService.checkOut(eq(1L), any(), any())).thenReturn(samplePass);

        mockMvc.perform(put("/api/visitors/1/check-out?gate=Gate 1&guard=Guard Kumar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CHECKED_OUT"));
    }

    @Test
    @WithMockUserPrincipal(role = "MEMBER")
    @DisplayName("GET /api/visitors/my-visitors returns resident's visitor history")
    void getMyVisitors_returns200() throws Exception {
        when(visitorPassService.getMyPasses(10L)).thenReturn(List.of(samplePass));

        mockMvc.perform(get("/api/visitors/my-visitors").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].passCode").value("MANA-7821"))
                .andExpect(jsonPath("$[0].residentId").value(10L));
    }

    @Test
    @WithMockUserPrincipal(role = "MEMBER")
    @DisplayName("A blocked tablet cannot check anyone in")
    void checkIn_blockedTablet() throws Exception {
        when(visitorPassService.getById(1L)).thenReturn(samplePass);
        when(gateTabletService.resolveGate(any(), eq("lost"), any()))
                .thenThrow(new com.manacommunity.api.sync.GateTabletBlockedException());

        mockMvc.perform(put("/api/visitors/1/check-in").header("X-Gate-Device", "lost"))
                .andExpect(status().isLocked());

        org.mockito.Mockito.verify(visitorPassService, org.mockito.Mockito.never()).checkIn(any(), any(), any(), any());
    }

    @Test
    @WithMockUserPrincipal(role = "MEMBER")
    @DisplayName("Looking up another community's pass is refused")
    void verify_otherCommunity() throws Exception {
        samplePass.setCommunityId(2L);
        when(visitorPassService.verifyPassCodeOrOtpOrPhone("MANA-7821", 1L)).thenReturn(samplePass);

        mockMvc.perform(get("/api/visitors/verify?query=MANA-7821")).andExpect(status().isForbidden());
    }
}
