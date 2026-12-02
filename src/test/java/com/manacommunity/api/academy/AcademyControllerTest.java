package com.manacommunity.api.academy;

import com.manacommunity.api.academy.controller.AcademyController;
import com.manacommunity.api.academy.service.AcademyService;
import com.manacommunity.api.platform.tenant.TenantRateLimitService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AcademyController.class)
class AcademyControllerTest extends BaseWebMvcTest {

    @MockitoBean
    private AcademyService academyService;

    @BeforeEach
    void allowTenantRateLimit() {
        when(tenantRateLimitService.checkTenant(any()))
                .thenReturn(new TenantRateLimitService.TenantRateLimitResult(true, 10000, 10000, Instant.now().getEpochSecond() + 60));
    }

    private static RequestPostProcessor mockPrincipal(Long userId, Long communityId, String role) {
        var auths = List.of(new SimpleGrantedAuthority("ROLE_" + role));
        UserPrincipal principal = new UserPrincipal(userId, role.toLowerCase() + "@mana.local", "pw", auths, null, communityId);
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, auths));
    }

    @Test
    void residentAcademyEndpointsRouteAndSerialize() throws Exception {
        RequestPostProcessor resident = mockPrincipal(10L, 1L, "USER");

        when(academyService.getCategories(1L)).thenReturn(List.of(Map.of("id", "cat-tech", "code", "TECH")));
        mockMvc.perform(get("/api/academy/categories").with(resident))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("TECH"));

        when(academyService.getPrograms(eq(1L), eq(10L), isNull(), isNull(), isNull(), eq("java"), eq(0), eq(20)))
                .thenReturn(List.of(Map.of("id", "5", "title", "Java Bootcamp")));
        mockMvc.perform(get("/api/academy/programs/search").param("q", "java").with(resident))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Java Bootcamp"));

        when(academyService.createProgram(any(), anyMap(), eq(false)))
                .thenReturn(Map.of("id", "9", "title", "Weekend Chess", "status", "OPEN"));
        mockMvc.perform(post("/api/academy/teaching/workshops")
                        .with(resident)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Weekend Chess\",\"category\":\"SPORTS\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"));

        when(academyService.enroll(eq(9L), any(), anyMap()))
                .thenReturn(Map.of("id", "12", "qrPassCode", "ACAD-PASS-9-10"));
        mockMvc.perform(post("/api/academy/programs/9/enroll")
                        .with(resident)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.qrPassCode").value("ACAD-PASS-9-10"));

        when(academyService.checkInByToken(any(), anyMap()))
                .thenReturn(Map.of("success", true, "status", "PRESENT"));
        mockMvc.perform(post("/api/academy/attendance/check-in")
                        .with(resident)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enrollmentId\":12,\"token\":\"ACAD-PASS-9-10\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        when(academyService.submitReview(eq(9L), any(), anyMap()))
                .thenReturn(Map.of("id", "3", "overallRating", 5));
        mockMvc.perform(post("/api/academy/programs/9/reviews")
                        .with(resident)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"overallRating\":5,\"reviewComment\":\"Clear workshop\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.overallRating").value(5));

        when(academyService.getMyCertificates(10L))
                .thenReturn(List.of(Map.of("certificateNumber", "ACAD-9-12-2026")));
        mockMvc.perform(get("/api/academy/certificates").with(resident))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].certificateNumber").value("ACAD-9-12-2026"));

        when(academyService.applyAsInstructor(any(), anyMap()))
                .thenReturn(Map.of("id", "7", "status", "APPLIED"));
        mockMvc.perform(post("/api/academy/instructors/apply")
                        .with(resident)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Resident Coach\",\"skills\":\"Chess\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("APPLIED"));

        when(academyService.getCheckoutOptions(1L)).thenReturn(Map.of("primaryGateway", "CASHFREE"));
        mockMvc.perform(get("/api/academy/checkout-options").with(resident))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.primaryGateway").value("CASHFREE"));

        when(academyService.createProgramPaymentOrder(eq(9L), any(), eq("CASHFREE")))
                .thenReturn(Map.of("provider", "CASHFREE", "gatewayOrderId", "CF-ORD-9"));
        mockMvc.perform(post("/api/academy/programs/9/payment-order")
                        .with(resident)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"gatewayProvider\":\"CASHFREE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gatewayOrderId").value("CF-ORD-9"));
    }

    @Test
    void adminEndpointsApproveInstructorsProgramsAndReturnStats() throws Exception {
        RequestPostProcessor admin = mockPrincipal(1L, 1L, "ADMIN");

        when(academyService.adminStats(1L))
                .thenReturn(Map.of("totalPrograms", 4, "totalResidentFaculty", 2));
        mockMvc.perform(get("/api/academy/admin/stats").with(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPrograms").value(4));

        when(academyService.updateInstructorStatus(eq(7L), any(), eq("APPROVED"), isNull()))
                .thenReturn(Map.of("id", "7", "status", "APPROVED"));
        mockMvc.perform(post("/api/academy/admin/instructors/7/approve").with(admin).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        when(academyService.approveOrRejectProgram(eq(9L), eq(1L), eq(true)))
                .thenReturn(Map.of("success", true, "status", "OPEN"));
        mockMvc.perform(post("/api/academy/admin/programs/9/approve").with(admin).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"));
    }
}
