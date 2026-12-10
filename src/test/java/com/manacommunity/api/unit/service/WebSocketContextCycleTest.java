package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.config.WebSocketConfig;
import com.manacommunity.api.security.JwtTokenProvider;
import com.manacommunity.api.security.StompSubscriptionInterceptor;
import com.manacommunity.api.service.ChatPresenceService;
import com.manacommunity.platform.websocket.ChatEventRedisPublisher;
import com.manacommunity.platform.websocket.ChatEventRedisSubscriber;
import com.manacommunity.platform.websocket.ChatPresenceRedisPublisher;
import com.manacommunity.platform.websocket.ChatPresenceRedisSubscriber;
import com.manacommunity.platform.websocket.ClusterStompRedisPublisher;
import com.manacommunity.platform.websocket.ClusterStompRedisSubscriber;
import com.manacommunity.platform.websocket.StompSecurityChannelInterceptor;
import com.manacommunity.platform.websocket.WebSocketSessionTracker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@DisplayName("WebSocket + Chat Presence Spring Context Wiring Test")
class WebSocketContextCycleTest {

    @Configuration
    static class TestMocks {
        @Bean JwtTokenProvider jwtTokenProvider() { return mock(JwtTokenProvider.class); }
        @Bean StompSubscriptionInterceptor stompSubscriptionInterceptor() { return mock(StompSubscriptionInterceptor.class); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
    }

    @Test
    @DisplayName("WebSocketConfig, brokerMessagingTemplate, StompSecurityChannelInterceptor, and ChatPresenceService wire without circular dependency")
    void springWebSocketContextLoadsWithoutCircularReference() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.register(
                    TestMocks.class,
                    WebSocketConfig.class,
                    WebSocketSessionTracker.class,
                    StompSecurityChannelInterceptor.class,
                    ChatPresenceRedisPublisher.class,
                    ChatPresenceRedisSubscriber.class,
                    ChatEventRedisPublisher.class,
                    ChatEventRedisSubscriber.class,
                    ClusterStompRedisPublisher.class,
                    ClusterStompRedisSubscriber.class,
                    ChatPresenceService.class
            );
            ctx.refresh();

            assertThat(ctx.getBean(SimpMessagingTemplate.class)).isNotNull();
            assertThat(ctx.getBean(ChatPresenceService.class)).isNotNull();
            assertThat(ctx.getBean(ChatPresenceRedisPublisher.class)).isNotNull();
            assertThat(ctx.getBean(ChatEventRedisPublisher.class)).isNotNull();
            assertThat(ctx.getBean(ClusterStompRedisPublisher.class)).isNotNull();
            assertThat(ctx.getBean(ClusterStompRedisSubscriber.class)).isNotNull();
            assertThat(ctx.getBean(StompSecurityChannelInterceptor.class)).isNotNull();
        }
    }
}
