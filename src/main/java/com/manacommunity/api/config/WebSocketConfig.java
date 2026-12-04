package com.manacommunity.api.config;

import com.manacommunity.api.security.CookieAuthHelper;
import com.manacommunity.api.security.JwtTokenProvider;
import com.manacommunity.api.security.StompSubscriptionInterceptor;
import com.manacommunity.platform.websocket.StompSecurityChannelInterceptor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.List;
import java.util.Map;

/**
 * STOMP-over-WebSocket configuration backing real-time chat (and any future
 * live push, e.g. the live auction).
 *
 * <ul>
 *   <li>Handshake endpoint: {@code /ws} (native WebSocket — no SockJS, so the
 *       browser client connects with a plain {@code ws://} URL).</li>
 *   <li>Simple in-memory broker on {@code /topic}; client sends to {@code /app}.</li>
 *   <li>A CONNECT-frame interceptor authenticates the STOMP session from the
 *       {@code Authorization: Bearer <jwt>} header (same tokens as the REST API,
 *       plus the dev {@code mock-token-<id>} convenience).</li>
 * </ul>
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final JwtTokenProvider jwtTokenProvider;
    private final Environment environment;
    private final StompSubscriptionInterceptor stompSubscriptionInterceptor;
    private final StompSecurityChannelInterceptor stompSecurityChannelInterceptor;
    private ThreadPoolTaskScheduler heartbeatScheduler;

    private static final String WS_ACCESS_COOKIE_ATTR = "WS_ACCESS_COOKIE_TOKEN";

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.security.TokenBlacklistService tokenBlacklistService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.user.repository.AppUserRepository userRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CookieAuthHelper cookieAuthHelper;

    @Value("${app.cors.allowed-origins:http://localhost:5173,http://localhost:3000}")
    private List<String> allowedOrigins;

    @Value("${app.security.mock-auth-enabled:false}")
    private boolean mockAuthEnabled;

    public WebSocketConfig(JwtTokenProvider jwtTokenProvider, Environment environment,
                           StompSubscriptionInterceptor stompSubscriptionInterceptor,
                           StompSecurityChannelInterceptor stompSecurityChannelInterceptor) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.environment = environment;
        this.stompSubscriptionInterceptor = stompSubscriptionInterceptor;
        this.stompSecurityChannelInterceptor = stompSecurityChannelInterceptor;
    }

    @PostConstruct
    void validateMockAuthProfile() {
        if (!mockAuthEnabled) return;
        boolean isLocal = java.util.Arrays.asList(environment.getActiveProfiles()).contains("local");
        if (!isLocal) {
            throw new IllegalStateException(
                    "WebSocket mock-auth is only allowed with the 'local' profile.");
        }
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .addInterceptors(new HandshakeInterceptor() {
                    @Override
                    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
                        if (request instanceof ServletServerHttpRequest servletReq) {
                            HttpServletRequest httpReq = servletReq.getServletRequest();
                            String token = extractAccessCookie(httpReq);
                            if (token != null && !token.isBlank()) {
                                attributes.put(WS_ACCESS_COOKIE_ATTR, token);
                            }
                        }
                        return true;
                    }

                    @Override
                    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                               WebSocketHandler wsHandler, Exception exception) {
                        // no-op
                    }
                })
                .setAllowedOriginPatterns(allowedOrigins.toArray(new String[0]));
    }

    private String extractAccessCookie(HttpServletRequest httpReq) {
        if (cookieAuthHelper != null) {
            return cookieAuthHelper.extractAccessToken(httpReq);
        }
        Cookie[] cookies = httpReq.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if (CookieAuthHelper.ACCESS_COOKIE.equals(cookie.getName())
                    && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("ws-heartbeat-");
        scheduler.initialize();
        this.heartbeatScheduler = scheduler;

        registry.enableSimpleBroker("/topic", "/queue")
                .setTaskScheduler(scheduler)
                .setHeartbeatValue(new long[]{10000L, 10000L});
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @PreDestroy
    void shutdownHeartbeatScheduler() {
        if (heartbeatScheduler != null) {
            heartbeatScheduler.shutdown();
        }
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor =
                        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
                    authenticate(accessor);
                }
                return message;
            }
        }, stompSubscriptionInterceptor, stompSecurityChannelInterceptor);
    }

    /** Resolves a user id from the CONNECT Authorization header or HttpOnly handshake cookie. */
    private void authenticate(StompHeaderAccessor accessor) {
        String token = null;
        String authHeader = accessor.getFirstNativeHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            token = authHeader.substring(7).trim();
        }
        if (token == null || token.isBlank()) {
            Map<String, Object> attrs = accessor.getSessionAttributes();
            if (attrs != null && attrs.get(WS_ACCESS_COOKIE_ATTR) instanceof String cookieToken && !cookieToken.isBlank()) {
                token = cookieToken;
            }
        }
        if (token == null || token.isBlank()) {
            return;
        }
        Long userId = null;
        String resolvedRole = "ROLE_USER";
        if (jwtTokenProvider.validateToken(token) && jwtTokenProvider.isAccessToken(token)) {
            if (tokenBlacklistService != null) {
                String jti = jwtTokenProvider.getJti(token);
                if (jti != null && tokenBlacklistService.isBlacklisted(jti)) {
                    return;
                }
                String sid = jwtTokenProvider.getSessionId(token);
                if (sid != null && !sid.isBlank() && tokenBlacklistService.isSessionRevoked(sid)) {
                    return;
                }
            }
            Long candidateUserId = jwtTokenProvider.getUserId(token);
            if (candidateUserId == null) {
                return;
            }
            if (userRepository != null) {
                var userOpt = userRepository.findById(candidateUserId);
                if (userOpt.isEmpty() || Boolean.FALSE.equals(userOpt.get().getIsActive())) {
                    return;
                }
                var user = userOpt.get();
                if (user.getTokenInvalidatedBefore() != null
                        && jwtTokenProvider.isIssuedBefore(token, user.getTokenInvalidatedBefore())) {
                    return;
                }
                if (user.getRole() != null && !user.getRole().isBlank()) {
                    String role = user.getRole().trim().toUpperCase();
                    resolvedRole = role.startsWith("ROLE_") ? role : "ROLE_" + role;
                }
            }
            userId = candidateUserId;
        } else if (mockAuthEnabled && token.startsWith("mock-token-")) {
            try {
                userId = Long.parseLong(token.substring("mock-token-".length()));
            } catch (NumberFormatException ignored) {
                // leave unauthenticated
            }
        }
        if (userId != null) {
            var auth = new UsernamePasswordAuthenticationToken(
                    String.valueOf(userId), null,
                    List.of(new SimpleGrantedAuthority(resolvedRole)));
            accessor.setUser(auth);
        }
    }
}
