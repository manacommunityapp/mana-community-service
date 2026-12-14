package com.manacommunity.api.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
//import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Base class for all @WebMvcTest controller tests.
 *
 * Provides:
 *  - MockMvc for HTTP request simulation
 *  - ObjectMapper for JSON serialization helpers
 *  - "test" profile → H2 datasource, mock-auth-enabled=false
 *  - @WithMockUserPrincipal annotation to inject a real UserPrincipal
 *
 * Security setup:
 *  The main SecurityConfig and MockJwtFilter are still loaded.
 *  With mock-auth-enabled=false, MockJwtFilter does NOT auto-authenticate.
 *  Annotate test methods with @WithMockUserPrincipal to set auth explicitly.
 */
@ActiveProfiles("test")
@org.springframework.context.annotation.Import(com.manacommunity.api.security.SecurityErrorWriter.class)
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc(addFilters = false)
public abstract class BaseWebMvcTest {

    @Autowired
    protected MockMvc mockMvc;

    protected ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.security.JwtTokenProvider jwtTokenProvider;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.user.repository.AppUserRepository userRepository;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.repository.RolePermissionRepository rolePermissionRepository;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.repository.CommunityModuleRepository communityModuleRepository;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.security.TokenBlacklistService tokenBlacklistService;

    // TenantFilter is part of every web slice and cannot be built without it.
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.security.CommunityMembershipService communityMembershipService;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.service.RolePermissionService rolePermissionService;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.security.CookieAuthHelper cookieAuthHelper;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.security.RsaKeyService rsaKeyService;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.ops.OpsMetricsCollector opsMetricsCollector;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.platform.idempotency.IdempotencyInterceptor idempotencyInterceptor;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.config.datasource.TenantConnectionGuard tenantConnectionGuard;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.api.platform.tenant.TenantRateLimitService tenantRateLimitService;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected org.springframework.messaging.simp.SimpMessagingTemplate simpMessagingTemplate;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.platform.ratelimit.RateLimitInterceptor rateLimitInterceptor;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    protected com.manacommunity.platform.ratelimit.DistributedRateLimitService distributedRateLimitService;

    @org.junit.jupiter.api.BeforeEach
    void setupBaseWebMvc() throws Exception {
        if (idempotencyInterceptor != null) {
            org.mockito.Mockito.when(idempotencyInterceptor.preHandle(
                    org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.any()))
                .thenReturn(true);
        }
        if (rateLimitInterceptor != null) {
            org.mockito.Mockito.when(rateLimitInterceptor.preHandle(
                    org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.any()))
                .thenReturn(true);
        }
    }

    protected String toJson(Object obj) throws Exception {
        return objectMapper.writeValueAsString(obj);
    }
}
