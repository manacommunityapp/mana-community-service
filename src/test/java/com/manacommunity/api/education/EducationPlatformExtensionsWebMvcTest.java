package com.manacommunity.api.education;

import com.manacommunity.api.education.controller.EducationPlatformExtensionController;
import com.manacommunity.api.education.controller.EducationSuperAdminController;
import com.manacommunity.api.education.service.EducationPlatformExtensionService;
import com.manacommunity.api.education.service.EducationSuperAdminService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.support.WithMockUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({
        EducationPlatformExtensionController.class,
        EducationSuperAdminController.class
})
class EducationPlatformExtensionsWebMvcTest extends BaseWebMvcTest {

    @MockitoBean private EducationPlatformExtensionService extensionService;
    @MockitoBean private EducationSuperAdminService superAdminService;

    @Test
    @WithMockUserPrincipal(id = 1L, role = "SUPER_ADMIN")
    void superAdminAndExtensionControllersRouteCleanly() throws Exception {
        when(superAdminService.overview(any())).thenReturn(Map.of("totalInstitutions", 12, "totalGroups", 3));
        mockMvc.perform(get("/api/education/super-admin/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalInstitutions").value(12))
                .andExpect(jsonPath("$.totalGroups").value(3));

        when(superAdminService.createGroup(any(), anyMap())).thenReturn(Map.of("id", 7, "code", "MANA-TRUST", "name", "Mana Educational Trust"));
        mockMvc.perform(post("/api/education/super-admin/groups")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"MANA-TRUST\",\"name\":\"Mana Educational Trust\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("MANA-TRUST"));

        when(superAdminService.togglePlatformModule(any(), eq("SURVEYS"), anyMap()))
                .thenReturn(Map.of("module_code", "SURVEYS", "platform_enabled", true));
        mockMvc.perform(put("/api/education/super-admin/modules/SURVEYS")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"platformEnabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.platform_enabled").value(true));

        when(extensionService.upsertBranding(any(), eq(1L), anyMap()))
                .thenReturn(Map.of("institution_id", 1, "custom_domain", "school.mana.edu"));
        mockMvc.perform(put("/api/education/institutions/1/branding")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customDomain\":\"school.mana.edu\",\"primaryColor\":\"#047857\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.custom_domain").value("school.mana.edu"));

        when(extensionService.createSurvey(any(), eq(1L), anyMap()))
                .thenReturn(Map.of("id", 21, "title", "Parent Transport Feedback", "status", "OPEN"));
        mockMvc.perform(post("/api/education/institutions/1/surveys")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Parent Transport Feedback\",\"audience\":\"PARENTS\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Parent Transport Feedback"));

        when(extensionService.recordHolisticAssessment(any(), eq(1L), eq(5L), anyMap()))
                .thenReturn(Map.of("id", 31, "proficiency_level", "EXEMPLARY"));
        mockMvc.perform(post("/api/education/institutions/1/students/5/holistic-assessments")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rubricId\":3,\"proficiencyLevel\":\"EXEMPLARY\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.proficiency_level").value("EXEMPLARY"));

        when(extensionService.restoreFromRecoveryBin(any(), eq(1L), eq(9L)))
                .thenReturn(Map.of("id", 9, "status", "RESTORED"));
        mockMvc.perform(post("/api/education/institutions/1/recovery-bin/9/restore").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESTORED"));

        when(extensionService.listCctvLinks(any(), eq(1L)))
                .thenReturn(List.of(Map.of("id", 2, "camera_code", "CAM-GATE-1", "zone_label", "Main Gate")));
        mockMvc.perform(get("/api/education/institutions/1/campus/cctv-links"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].camera_code").value("CAM-GATE-1"));
    }
}
