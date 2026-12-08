package com.manacommunity.api.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.manacommunity.api.config.WebSocketConfig;
import com.manacommunity.api.repository.AuditLogRepository;
import com.manacommunity.api.repository.CommunityModuleRepository;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.OtpService;
import com.manacommunity.api.service.RolePermissionService;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.controller.AuthController;
import com.manacommunity.api.user.dto.AuthResponse;
import com.manacommunity.api.user.dto.ChangePasswordRequest;
import com.manacommunity.api.user.dto.LoginRequest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.UserSession;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.repository.UserSessionRepository;
import com.manacommunity.api.user.security.SessionService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.AuthService;
import com.manacommunity.api.user.service.impl.AuthServiceImpl;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("Web HttpOnly Cookie, CSRF, Rotation & Session Security")
class WebCookieAndCsrfSecurityTest {

    private static final String TEST_SECRET = "very-secure-256-bit-secret-key-for-testing-only-1234567890!";

    private CookieAuthHelper cookieAuthHelper;
    private CsrfDoubleSubmitFilter csrfFilter;
    private TokenBlacklistService tokenBlacklistService;
    private JwtTokenProvider jwtTokenProvider;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @BeforeEach
    void setUp() {
        cookieAuthHelper = new CookieAuthHelper(900_000L, 604_800_000L, true, "", "Lax");
        csrfFilter = new CsrfDoubleSubmitFilter(cookieAuthHelper);
        tokenBlacklistService = new TokenBlacklistService(null);
        jwtTokenProvider = new JwtTokenProvider(
                TEST_SECRET, 900_000L, 604_800_000L, "mana-community", "mana-api", true);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Nested
    @DisplayName("CSRF Double-Submit Protection")
    class CsrfProtection {

        @Test
        @DisplayName("rejects mutating cookie-authenticated requests without X-XSRF-TOKEN header (403)")
        void missingCsrfHeader_returns403() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/bookings");
            req.setCookies(
                    new Cookie("access_token", "valid-cookie-jwt"),
                    new Cookie("XSRF-TOKEN", "csrf-secret-123")
            );
            MockHttpServletResponse res = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            csrfFilter.doFilter(req, res, chain);

            assertThat(res.getStatus()).isEqualTo(403);
            assertThat(res.getContentAsString()).contains("CSRF_VALIDATION_FAILED");
            assertThat(chain.getRequest()).isNull();
        }

        @Test
        @DisplayName("rejects mutating requests when X-XSRF-TOKEN does not match XSRF-TOKEN cookie (403)")
        void mismatchedCsrfHeader_returns403() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest("DELETE", "/api/user/sessions/2");
            req.setCookies(
                    new Cookie("access_token", "valid-cookie-jwt"),
                    new Cookie("XSRF-TOKEN", "csrf-secret-123")
            );
            req.addHeader("X-XSRF-TOKEN", "wrong-csrf-token");
            MockHttpServletResponse res = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            csrfFilter.doFilter(req, res, chain);

            assertThat(res.getStatus()).isEqualTo(403);
            assertThat(chain.getRequest()).isNull();
        }

        @Test
        @DisplayName("allows mutating cookie-authenticated requests when X-XSRF-TOKEN matches cookie")
        void matchingCsrfHeader_allowsRequest() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/refresh");
            req.setCookies(
                    new Cookie("refresh_token", "valid-refresh-cookie"),
                    new Cookie("XSRF-TOKEN", "csrf-secret-abc")
            );
            req.addHeader("X-XSRF-TOKEN", "csrf-secret-abc");
            MockHttpServletResponse res = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            csrfFilter.doFilter(req, res, chain);

            assertThat(res.getStatus()).isEqualTo(200);
            assertThat(chain.getRequest()).isNotNull();
        }

        @Test
        @DisplayName("allows mobile Bearer requests without cookies or CSRF header")
        void mobileBearerRequest_withoutCookies_bypassesCsrf() throws Exception {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/bookings");
            req.addHeader("X-Platform", "mobile");
            req.addHeader("Authorization", "Bearer mobile-jwt-token");
            MockHttpServletResponse res = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            csrfFilter.doFilter(req, res, chain);

            assertThat(res.getStatus()).isEqualTo(200);
            assertThat(chain.getRequest()).isNotNull();
        }
    }

    @Nested
    @DisplayName("Web Cookie Auth & Token Redaction vs Mobile Contract")
    class ControllerCookieContract {

        @Test
        @DisplayName("web /login emits Secure+HttpOnly cookies and redacts tokens from JSON body; /csrf issues XSRF cookie")
        void webLogin_setsSecureHttpOnlyCookiesAndRedactsJsonBody() throws Exception {
            AuthService authService = mock(AuthService.class);
            RsaKeyService rsaKeyService = mock(RsaKeyService.class);

            AuthController controller = new AuthController();
            ReflectionTestUtils.setField(controller, "authService", authService);
            ReflectionTestUtils.setField(controller, "cookieAuthHelper", cookieAuthHelper);
            ReflectionTestUtils.setField(controller, "rsaKeyService", rsaKeyService);

            AuthResponse serviceResp = new AuthResponse(
                    "42", "Login successful!", "access-jwt-secret",
                    "Web Resident", "web@mana.test", "RESIDENT", 7L, LocalDate.of(1992, 5, 1));
            serviceResp.setRefreshToken("refresh-jwt-secret");
            when(authService.loginUser(any())).thenReturn(serviceResp);

            MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                    .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                    .addFilters(csrfFilter)
                    .build();

            mvc.perform(get("/api/auth/csrf").header("X-Platform", "web"))
                    .andExpect(status().isNoContent())
                    .andExpect(header().exists("Set-Cookie"));

            LoginRequest loginReq = TestDataBuilder.loginRequest("web@mana.test", "StrongPass@123");
            MvcResult res = mvc.perform(post("/api/auth/login")
                            .header("X-Platform", "web")
                            .contentType("application/json")
                            .content(objectMapper.writeValueAsString(loginReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.userId").value("42"))
                    .andExpect(jsonPath("$.token").doesNotExist())
                    .andExpect(jsonPath("$.refreshToken").doesNotExist())
                    .andReturn();

            List<String> setCookies = res.getResponse().getHeaders("Set-Cookie");
            assertThat(setCookies).anyMatch(c -> c.startsWith("access_token=access-jwt-secret")
                    && c.contains("HttpOnly") && c.contains("Secure") && c.contains("SameSite=Lax"));
            assertThat(setCookies).anyMatch(c -> c.startsWith("refresh_token=refresh-jwt-secret")
                    && c.contains("HttpOnly") && c.contains("Secure") && c.contains("SameSite=Lax"));
            assertThat(setCookies).anyMatch(c -> c.startsWith("XSRF-TOKEN=")
                    && !c.contains("HttpOnly") && c.contains("Secure"));
        }

        @Test
        @DisplayName("mobile /login preserves access and refresh tokens in JSON body")
        void mobileLogin_preservesJsonTokens() throws Exception {
            AuthService authService = mock(AuthService.class);
            RsaKeyService rsaKeyService = mock(RsaKeyService.class);

            AuthController controller = new AuthController();
            ReflectionTestUtils.setField(controller, "authService", authService);
            ReflectionTestUtils.setField(controller, "cookieAuthHelper", cookieAuthHelper);
            ReflectionTestUtils.setField(controller, "rsaKeyService", rsaKeyService);

            AuthResponse serviceResp = new AuthResponse(
                    "42", "Login successful!", "mobile-access-jwt",
                    "Mobile Resident", "mob@mana.test", "RESIDENT", 7L, LocalDate.of(1992, 5, 1));
            serviceResp.setRefreshToken("mobile-refresh-jwt");
            when(authService.loginUser(any())).thenReturn(serviceResp);

            MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                    .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                    .addFilters(csrfFilter)
                    .build();

            LoginRequest loginReq = TestDataBuilder.loginRequest("mob@mana.test", "StrongPass@123");
            mvc.perform(post("/api/auth/login")
                            .header("X-Platform", "mobile")
                            .contentType("application/json")
                            .content(objectMapper.writeValueAsString(loginReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.token").value("mobile-access-jwt"))
                    .andExpect(jsonPath("$.refreshToken").value("mobile-refresh-jwt"));
        }

        @Test
        @DisplayName("change-password blacklists caller tokens and clears web auth cookies")
        void changePassword_clearsCookiesAndBlacklistsTokens() throws Exception {
            AuthService authService = mock(AuthService.class);
            RsaKeyService rsaKeyService = mock(RsaKeyService.class);

            AuthController controller = new AuthController();
            ReflectionTestUtils.setField(controller, "authService", authService);
            ReflectionTestUtils.setField(controller, "cookieAuthHelper", cookieAuthHelper);
            ReflectionTestUtils.setField(controller, "rsaKeyService", rsaKeyService);

            UserPrincipal principal = new UserPrincipal(42L, "web@mana.test", "hash", List.of());
            ChangePasswordRequest body = new ChangePasswordRequest();
            body.setCurrentPassword("OldPass@123");
            body.setNewPassword("NewStrongPass@123!");
            body.setConfirmPassword("NewStrongPass@123!");

            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/change-password");
            req.addHeader("X-Platform", "web");
            req.setCookies(
                    new Cookie("access_token", "acc-token-1"),
                    new Cookie("refresh_token", "ref-token-1"),
                    new Cookie("XSRF-TOKEN", "csrf-1")
            );
            req.addHeader("X-XSRF-TOKEN", "csrf-1");
            MockHttpServletResponse res = new MockHttpServletResponse();

            controller.changePassword(principal, body, req, res);

            verify(authService).changePassword(42L, body, "acc-token-1", "ref-token-1");
            assertThat(res.getHeaders("Set-Cookie")).hasSize(3)
                    .allSatisfy(cookie -> assertThat(cookie).contains("Max-Age=0"));
        }
    }

    @Nested
    @DisplayName("Refresh-Token Rotation, Replay Containment & Session Revocation")
    class RotationAndSessionInvalidation {

        @Test
        @DisplayName("replaying a rotated refresh token triggers REFRESH_TOKEN_REUSED and terminates active sessions")
        void refreshTokenReplay_revokesAllUserSessions() {
            AppUserRepository userRepo = mock(AppUserRepository.class);
            SessionService sessionService = mock(SessionService.class);
            AuditLogService auditLog = mock(AuditLogService.class);

            AppUser user = TestDataBuilder.adminUser();
            user.setId(55L);

            String refresh1 = jwtTokenProvider.generateRefreshTokenForContext(
                    user, 1L, null, null, List.of("ADMIN"), "sid-session-1");
            String refresh1Jti = jwtTokenProvider.getJti(refresh1);

            when(userRepo.findById(55L)).thenReturn(Optional.of(user));

            AuthServiceImpl service = new AuthServiceImpl();
            ReflectionTestUtils.setField(service, "userRepository", userRepo);
            ReflectionTestUtils.setField(service, "jwtTokenProvider", jwtTokenProvider);
            ReflectionTestUtils.setField(service, "auditLog", auditLog);
            ReflectionTestUtils.setField(service, "sessionService", sessionService);
            ReflectionTestUtils.setField(service, "communityModuleService", mock(CommunityModuleService.class));
            ReflectionTestUtils.setField(service, "rolePermissionService", mock(RolePermissionService.class));
            ReflectionTestUtils.setField(service, "tokenBlacklistService", tokenBlacklistService);

            // First exchange consumes refresh1 and preserves session sid-session-1 on rotated refresh2
            AuthResponse rotated = service.refreshToken(refresh1);
            assertThat(rotated.getRefreshToken()).isNotBlank();
            assertThat(tokenBlacklistService.isBlacklisted(refresh1Jti)).isTrue();
            assertThat(jwtTokenProvider.getSessionId(rotated.getToken())).isEqualTo("sid-session-1");
            assertThat(jwtTokenProvider.getSessionId(rotated.getRefreshToken())).isEqualTo("sid-session-1");

            // Replay of already-consumed refresh1 triggers breach containment
            assertThatThrownBy(() -> service.refreshToken(refresh1))
                    .isInstanceOf(com.manacommunity.api.exception.ManaCommunityException.class)
                    .hasMessageContaining("already been used");

            verify(sessionService).endSession(55L);
            assertThat(user.getTokenInvalidatedBefore()).isNotNull();
            verify(userRepo, atLeastOnce()).save(user);
        }

        @Test
        @DisplayName("revoking a specific session ID blocks only that session in JwtAuthenticationFilter and WebSocket")
        void sessionRevocation_blocksRevokedSidAcrossRestAndWebSocket() throws Exception {
            AppUserRepository userRepo = mock(AppUserRepository.class);
            UserSessionRepository sessionRepo = mock(UserSessionRepository.class);
            AuditLogService auditLog = mock(AuditLogService.class);

            AppUser user = TestDataBuilder.adminUser();
            user.setId(77L);
            user.setIsActive(true);
            when(userRepo.findById(77L)).thenReturn(Optional.of(user));
            when(userRepo.findByIdWithCommunity(77L)).thenReturn(Optional.of(user));

            UserSession s1 = UserSession.builder().id(101L).userId(77L).sessionId("sid-A").status(UserSession.ACTIVE).build();
            UserSession s2 = UserSession.builder().id(102L).userId(77L).sessionId("sid-B").status(UserSession.ACTIVE).build();
            when(sessionRepo.findByUserIdAndStatusOrderByLoginAtDesc(77L, UserSession.ACTIVE))
                    .thenReturn(List.of(s1, s2));

            SessionService sessionService = new SessionService(sessionRepo, auditLog);
            ReflectionTestUtils.setField(sessionService, "tokenBlacklistService", tokenBlacklistService);

            String tokenA = jwtTokenProvider.generateTokenForContext(user, 1L, null, null, List.of("ADMIN"), List.of(), "sid-A");
            String tokenB = jwtTokenProvider.generateTokenForContext(user, 1L, null, null, List.of("ADMIN"), List.of(), "sid-B");

            // Revoke all other sessions while keeping sid-B (id=102)
            int revokedCount = sessionService.revokeOtherSessions(77L, 102L);
            assertThat(revokedCount).isEqualTo(1);
            assertThat(tokenBlacklistService.isSessionRevoked("sid-A")).isTrue();
            assertThat(tokenBlacklistService.isSessionRevoked("sid-B")).isFalse();

            // JwtAuthenticationFilter rejects cookie-backed tokenA, accepts cookie-backed tokenB
            JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(
                    jwtTokenProvider,
                    userRepo,
                    mock(RolePermissionRepository.class),
                    mock(CommunityModuleRepository.class),
                    new MockEnvironment(),
                    tokenBlacklistService,
                    mock(RolePermissionService.class)
            );

            MockHttpServletRequest reqA = new MockHttpServletRequest("GET", "/api/users/me");
            reqA.setCookies(new Cookie("access_token", tokenA));
            jwtFilter.doFilter(reqA, new MockHttpServletResponse(), new MockFilterChain());
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();

            SecurityContextHolder.clearContext();
            MockHttpServletRequest reqB = new MockHttpServletRequest("GET", "/api/users/me");
            reqB.setCookies(new Cookie("access_token", tokenB));
            jwtFilter.doFilter(reqB, new MockHttpServletResponse(), new MockFilterChain());
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
            assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo(user.getEmail());

            // WebSocket handshake/STOMP CONNECT accepts HttpOnly cookie tokenB and rejects revoked tokenA
            WebSocketConfig wsConfig = new WebSocketConfig(
                    jwtTokenProvider,
                    new MockEnvironment(),
                    mock(StompSubscriptionInterceptor.class),
                    mock(com.manacommunity.platform.websocket.StompSecurityChannelInterceptor.class)
            );
            ReflectionTestUtils.setField(wsConfig, "tokenBlacklistService", tokenBlacklistService);
            ReflectionTestUtils.setField(wsConfig, "userRepository", userRepo);
            ReflectionTestUtils.setField(wsConfig, "cookieAuthHelper", cookieAuthHelper);

            StompHeaderAccessor validConnect = StompHeaderAccessor.create(StompCommand.CONNECT);
            validConnect.setSessionAttributes(new HashMap<>(Map.of("WS_ACCESS_COOKIE_TOKEN", tokenB)));
            ReflectionTestUtils.invokeMethod(wsConfig, "authenticate", validConnect);
            assertThat(validConnect.getUser()).isNotNull();
            assertThat(validConnect.getUser().getName()).isEqualTo("77");

            StompHeaderAccessor revokedConnect = StompHeaderAccessor.create(StompCommand.CONNECT);
            revokedConnect.setSessionAttributes(new HashMap<>(Map.of("WS_ACCESS_COOKIE_TOKEN", tokenA)));
            ReflectionTestUtils.invokeMethod(wsConfig, "authenticate", revokedConnect);
            assertThat(revokedConnect.getUser()).isNull();

            // Already-connected session sid-B gets blocked on SEND/SUBSCRIBE once sid-B is subsequently revoked
            var inboundInterceptor = ReflectionTestUtils.invokeMethod(wsConfig, "createInboundAuthInterceptor");
            assertThat(inboundInterceptor).isInstanceOf(org.springframework.messaging.support.ChannelInterceptor.class);
            var interceptor = (org.springframework.messaging.support.ChannelInterceptor) inboundInterceptor;
            Map<String, Object> activeWsAttrs = new HashMap<>(Map.of("WS_ACCESS_COOKIE_TOKEN", tokenB));
            StompHeaderAccessor initialConnect = StompHeaderAccessor.create(StompCommand.CONNECT);
            initialConnect.setSessionAttributes(activeWsAttrs);
            initialConnect.setLeaveMutable(true);
            Message<?> connectMsg = MessageBuilder.createMessage(new byte[0], initialConnect.getMessageHeaders());
            assertThat(interceptor.preSend(connectMsg, mock(MessageChannel.class))).isNotNull();
            assertThat(initialConnect.getUser()).isNotNull();

            StompHeaderAccessor sendBeforeRevoke = StompHeaderAccessor.create(StompCommand.SEND);
            sendBeforeRevoke.setSessionAttributes(activeWsAttrs);
            sendBeforeRevoke.setUser(initialConnect.getUser());
            assertThat(interceptor.preSend(
                    MessageBuilder.createMessage(new byte[0], sendBeforeRevoke.getMessageHeaders()),
                    mock(MessageChannel.class))).isNotNull();

            when(sessionRepo.findByIdAndUserId(102L, 77L)).thenReturn(Optional.of(s2));
            assertThat(sessionService.revokeSession(77L, 102L)).isTrue();

            StompHeaderAccessor sendAfterRevoke = StompHeaderAccessor.create(StompCommand.SEND);
            sendAfterRevoke.setSessionAttributes(activeWsAttrs);
            sendAfterRevoke.setUser(initialConnect.getUser());
            sendAfterRevoke.setLeaveMutable(true);
            assertThat(interceptor.preSend(
                    MessageBuilder.createMessage(new byte[0], sendAfterRevoke.getMessageHeaders()),
                    mock(MessageChannel.class))).isNull();
        }
    }
}
