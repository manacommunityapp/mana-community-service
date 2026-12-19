package com.manacommunity.api.socialhub.controller;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.social.controller.SocialGroupController;
import com.manacommunity.api.social.entity.SocialGroup;
import com.manacommunity.api.social.service.SocialGroupService;
import com.manacommunity.api.socialcircle.controller.KittyPartyCircleController;
import com.manacommunity.api.socialcircle.service.KittyPartyCircleService;
import com.manacommunity.api.socialhub.config.SocialHubFeatureFlags;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.CircleResponse;
import com.manacommunity.api.socialhub.dto.SocialHubDtos.HubBootstrapResponse;
import com.manacommunity.api.socialhub.service.SocialHubCircleService;
import com.manacommunity.api.socialhub.service.SocialHubCompatibilityFacade;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.List;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@DisplayName("Social Hub vs legacy route collision contract tests")
class SocialHubPathCollisionTest {

    @Mock private SocialHubCircleService hubCircleService;
    @Mock private LoggedInUserService loggedInUserService;
    @Mock private SocialGroupService socialGroupService;
    @Mock private SocialHubCompatibilityFacade compatibilityFacade;
    @Mock private KittyPartyCircleService kittyCircleService;

    private MockMvc mockMvc;
    private AppUser viewer;

    @BeforeEach
    void setUp() {
        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(
                true, "", true, false, false, false, "", "");
        SocialHubController hubController = new SocialHubController(
                hubCircleService, loggedInUserService, flags);
        SocialGroupController socialGroupController = new SocialGroupController(
                socialGroupService, loggedInUserService, compatibilityFacade);
        KittyPartyCircleController kittyController = new KittyPartyCircleController(
                kittyCircleService, loggedInUserService, compatibilityFacade);

        viewer = user(1L, 10L);
        UserPrincipal principal = new UserPrincipal(
                1L, "owner@example.test", "", List.of(), viewer);

        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(viewer);

        mockMvc = MockMvcBuilders.standaloneSetup(hubController, socialGroupController, kittyController)
                .setMessageConverters(new MappingJackson2HttpMessageConverter())
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    @Override
                    public boolean supportsParameter(MethodParameter parameter) {
                        return parameter.getParameterType().equals(UserPrincipal.class)
                                || parameter.getParameterType().equals(Pageable.class);
                    }

                    @Override
                    public Object resolveArgument(MethodParameter parameter,
                                                  ModelAndViewContainer mavContainer,
                                                  NativeWebRequest webRequest,
                                                  WebDataBinderFactory binderFactory) {
                        if (parameter.getParameterType().equals(UserPrincipal.class)) {
                            return principal;
                        }
                        return PageRequest.of(0, 20);
                    }
                })
                .build();
    }

    @Test
    @DisplayName("GET /api/v1/social/hub/bootstrap resolves to canonical hub controller over legacy /{id}")
    void hubBootstrap_winsOverLegacyVariableMapping() throws Exception {
        when(hubCircleService.getHubBootstrap(viewer)).thenReturn(
                HubBootstrapResponse.builder()
                        .communityId(10L)
                        .enabled(true)
                        .readEnabled(true)
                        .writeEnabled(false)
                        .canonicalBasePath("/api/v1/social")
                        .supportedCapabilities(List.of("MEMBERSHIP"))
                        .readableCapabilities(List.of("MEMBERSHIP"))
                        .writableCapabilities(List.of())
                        .legacyFallbackAvailable(true)
                        .build());

        mockMvc.perform(get("/api/v1/social/hub/bootstrap"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canonicalBasePath").value("/api/v1/social"))
                .andExpect(jsonPath("$.legacyFallbackAvailable").value(true));

        verify(hubCircleService).getHubBootstrap(viewer);
    }

    @Test
    @DisplayName("GET /api/v1/social/invitations resolves to canonical hub controller over legacy /{id}")
    void hubInvitations_winsOverLegacyVariableMapping() throws Exception {
        when(hubCircleService.listMyInvitations(viewer)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/social/invitations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        verify(hubCircleService).listMyInvitations(viewer);
    }

    @Test
    @DisplayName("GET /api/v1/social/circles resolves to canonical hub controller, not legacy Long /{id}")
    void hubCirclesList_winsOverLegacyVariableMapping() throws Exception {
        when(hubCircleService.discoverCircles(
                eq(viewer), isNull(), isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(
                        List.of(CircleResponse.builder().id(100L).name("Hub Circle").build()),
                        PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/social/circles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Hub Circle"));
    }

    @Test
    @DisplayName("Numeric GET /api/v1/social/{id} still resolves to the legacy social group controller")
    void numericLegacySocialPath_stillResolvesToLegacyController() throws Exception {
        SocialGroup group = SocialGroup.builder()
                .id(55L)
                .communityId(10L)
                .createdBy(1L)
                .name("Legacy Group")
                .isActive(true)
                .build();
        when(compatibilityFacade.getSocialGroupDetails(eq(viewer), eq(55L), any(Supplier.class)))
                .thenReturn(group);

        mockMvc.perform(get("/api/v1/social/55"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(55))
                .andExpect(jsonPath("$.name").value("Legacy Group"));

        verify(compatibilityFacade).getSocialGroupDetails(eq(viewer), eq(55L), any(Supplier.class));
    }

    private static AppUser user(Long id, Long communityId) {
        Community community = new Community();
        community.setId(communityId);
        AppUser user = new AppUser();
        user.setId(id);
        user.setFullName("User " + id);
        user.setCommunity(community);
        return user;
    }
}
