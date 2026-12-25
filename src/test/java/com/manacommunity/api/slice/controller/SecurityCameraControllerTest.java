package com.manacommunity.api.slice.controller;

import com.manacommunity.api.security.camera.SecurityCamera;
import com.manacommunity.api.security.camera.SecurityCameraController;
import com.manacommunity.api.security.camera.SecurityCameraRepository;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SecurityCameraController.class)
@AutoConfigureMockMvc(addFilters = false)
class SecurityCameraControllerTest extends BaseWebMvcTest {

    @MockitoBean
    private SecurityCameraRepository cameraRepository;

    @AfterEach
    void clear() {
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void cameraListAndSnapshotExposeFrontendAndLegacyFields() throws Exception {
        SecurityCamera cam = new SecurityCamera();
        cam.setId(7L);
        cam.setCommunityId(10L);
        cam.setName("Main Gate Cam");
        cam.setLocation("Gate A");
        cam.setStatus("ONLINE");
        cam.setCreatedAt(LocalDateTime.of(2026, 12, 25, 10, 0));

        when(cameraRepository.findByCommunityIdAndIsActiveTrueOrderByNameAsc(10L)).thenReturn(List.of(cam));
        when(cameraRepository.findById(7L)).thenReturn(Optional.of(cam));
        when(cameraRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        AppUser caller = AppUser.builder().id(1L).role("ADMIN").build();
        UserPrincipal principal = new UserPrincipal(1L, "admin@test", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), caller);
        // Set communityId directly if needed or use mock
        SecurityCamera cam2 = cam;
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

        // Using a principal with communityId via Community:
        com.manacommunity.api.model.Community comm = com.manacommunity.api.model.Community.builder().id(10L).build();
        caller.setCommunity(comm);
        UserPrincipal scopedPrincipal = new UserPrincipal(1L, "admin@test", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), caller);
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(scopedPrincipal, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

        mockMvc.perform(get("/api/security/cameras"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].communityId").value(10))
                .andExpect(jsonPath("$[0].createdAt").exists())
                .andExpect(jsonPath("$[0].name").value("Main Gate Cam"));

        mockMvc.perform(post("/api/security/cameras/7/snapshot"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cameraId").value(7))
                .andExpect(jsonPath("$.cameraName").value("Main Gate Cam"))
                .andExpect(jsonPath("$.capturedAt").exists())
                .andExpect(jsonPath("$.takenAt").exists());
    }
}
