package com.manacommunity.api.resilience;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.education.config.EducationCacheConfig;
import com.manacommunity.api.security.TokenBlacklistService;
import com.manacommunity.platform.ratelimit.RedisSlidingWindowRateLimiter;
import com.manacommunity.platform.websocket.ClusterStompRedisPublisher;
import com.manacommunity.platform.websocket.ClusterStompRedisSubscriber;
import com.manacommunity.platform.websocket.SportsMatchRedisPublisher;
import com.manacommunity.platform.websocket.SportsMatchRedisSubscriber;
import com.manacommunity.platform.websocket.SportsWebSocketRedisConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Verifies Redis failure/recovery semantics across security, rate limiting, read caches,
 * and two-instance STOMP Pub/Sub fan-out.
 */
class RedisFailureRecoveryAndMultiInstanceBroadcastTest {

    @Test
    @DisplayName("TokenBlacklistService degrades gracefully on Redis outage and fails closed when distributed mode is required")
    @SuppressWarnings("unchecked")
    void tokenBlacklist_redisOutageFallback_andFailClosedMode() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        doThrow(new RedisConnectionFailureException("Connection refused"))
                .when(valueOps).set(anyString(), anyString(), anyLong(), any());
        when(redisTemplate.hasKey(anyString()))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));

        TokenBlacklistService fallbackService = new TokenBlacklistService(redisTemplate);
        long futureExpiry = System.currentTimeMillis() + 60_000L;

        // Default single-node fallback mode: falls back to local map and preserves revocation check
        fallbackService.blacklist("jti-outage-1", futureExpiry);
        assertThat(fallbackService.isBlacklisted("jti-outage-1")).isTrue();
        assertThat(fallbackService.isBlacklisted("jti-clean-2")).isFalse();

        // Distributed strict mode: throws on write and rejects (returns true) on read failure
        TokenBlacklistService strictService = new TokenBlacklistService(redisTemplate);
        ReflectionTestUtils.setField(strictService, "requireDistributedBlacklist", true);
        assertThatThrownBy(() -> strictService.blacklist("jti-strict-1", futureExpiry))
                .isInstanceOf(IllegalStateException.class);
        assertThat(strictService.isBlacklisted("jti-any")).isTrue();
    }

    @Test
    @DisplayName("RedisSlidingWindowRateLimiter returns null during Redis outage and recovers once Redis reconnects")
    @SuppressWarnings("unchecked")
    void rateLimiter_failsOpenToLocalFallbackDuringOutage_andRecovers() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        AtomicBoolean redisUp = new AtomicBoolean(false);

        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    if (!redisUp.get()) {
                        throw new RedisConnectionFailureException("Redis timed out");
                    }
                    return 1L;
                });

        RedisSlidingWindowRateLimiter limiter = new RedisSlidingWindowRateLimiter(redisTemplate);

        // During Redis outage -> returns null so TenantRateLimitService delegates cleanly to local limiter
        assertThat(limiter.tryAcquire("rl:tenant:101", 60_000L, 100)).isNull();

        // After Redis recovers -> resumes enforced Lua quota evaluation
        redisUp.set(true);
        assertThat(limiter.tryAcquire("rl:tenant:101", 60_000L, 100)).isTrue();
    }

    @Test
    @DisplayName("EducationCacheConfig CacheErrorHandler fails open without propagating Redis errors")
    void educationCache_errorHandler_swallowsRedisExceptionsForFailOpenReads() {
        EducationCacheConfig config = new EducationCacheConfig();
        CacheErrorHandler handler = config.errorHandler();
        Cache cache = mock(Cache.class);
        when(cache.getName()).thenReturn(EducationCacheConfig.CACHE_TIMETABLE);
        RedisConnectionFailureException ex = new RedisConnectionFailureException("Redis down");

        handler.handleCacheGetError(ex, cache, "1:2");
        handler.handleCachePutError(ex, cache, "1:2", List.of());
        handler.handleCacheEvictError(ex, cache, "1:2");
        handler.handleCacheClearError(ex, cache);
    }

    @Test
    @DisplayName("SportsMatchRedisPublisher fans out live score updates across two independent backend STOMP instances and survives outage")
    void multiInstancePubSub_fansOutToMultipleInstances_andFallsBackWhenRedisDown() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();

        // Simulated cluster bus: forwards published Redis messages to two independent backend subscriber instances
        SimpMessagingTemplate brokerInstanceA = mock(SimpMessagingTemplate.class);
        SimpMessagingTemplate brokerInstanceB = mock(SimpMessagingTemplate.class);
        SportsMatchRedisSubscriber subscriberA = new SportsMatchRedisSubscriber(brokerInstanceA, objectMapper);
        SportsMatchRedisSubscriber subscriberB = new SportsMatchRedisSubscriber(brokerInstanceB, objectMapper);

        List<String> redisWireMessages = new CopyOnWriteArrayList<>();
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        AtomicBoolean redisAvailable = new AtomicBoolean(true);

        doAnswer(inv -> {
            if (!redisAvailable.get()) {
                throw new RedisConnectionFailureException("Redis cluster unreachable");
            }
            String channel = inv.getArgument(0);
            String body = inv.getArgument(1);
            redisWireMessages.add(body);
            DefaultMessage wireMsg = new DefaultMessage(
                    channel.getBytes(StandardCharsets.UTF_8),
                    body.getBytes(StandardCharsets.UTF_8)
            );
            // Deliver concurrently to both app instances subscribed on the topic
            subscriberA.onMessage(wireMsg, null);
            subscriberB.onMessage(wireMsg, null);
            return null;
        }).when(redisTemplate).convertAndSend(eq(SportsWebSocketRedisConfig.MATCH_EVENTS_CHANNEL), anyString());

        SportsMatchRedisPublisher publisherOnInstanceA =
                new SportsMatchRedisPublisher(redisTemplate, brokerInstanceA, objectMapper);

        Map<String, Object> scoreDelta = Map.of(
                "matchId", 88L,
                "scoreTeamA", "142/3",
                "lastBall", Map.of("runs", 6)
        );
        publisherOnInstanceA.publishEvent(scoreDelta, 88L);

        assertThat(redisWireMessages).hasSize(1);
        verify(brokerInstanceA).convertAndSend(eq("/topic/matches/88/live"), any(JsonNode.class));
        verify(brokerInstanceB).convertAndSend(eq("/topic/matches/88/live"), any(JsonNode.class));
        verify(brokerInstanceA).convertAndSend(eq("/topic/match/88"), any(JsonNode.class));
        verify(brokerInstanceB).convertAndSend(eq("/topic/match/88"), any(JsonNode.class));

        // Outage: strict outbox publish notifies local broker AND throws IllegalStateException so outbox retries
        redisAvailable.set(false);
        String serialized = objectMapper.writeValueAsString(scoreDelta);
        assertThatThrownBy(() -> publisherOnInstanceA.publishSerializedStrict(serialized, 88L))
                .isInstanceOf(IllegalStateException.class);
        verify(brokerInstanceA, times(2)).convertAndSend(eq("/topic/matches/88/live"), any(Object.class));

        // Non-strict publishEvent degrades cleanly to local broker without throwing
        publisherOnInstanceA.publishEvent(scoreDelta, 88L);
        verify(brokerInstanceA, times(3)).convertAndSend(eq("/topic/matches/88/live"), any(Object.class));
    }

    @Test
    @DisplayName("ClusterStompRedisPublisher fans out topics and user queues across two instances, falls back when Redis down, and bypasses Redis when relay enabled")
    void clusterStompBridge_fansOutTopicsAndUserQueuesAcrossTwoInstances() {
        ObjectMapper objectMapper = new ObjectMapper();
        SimpMessagingTemplate brokerInstanceA = mock(SimpMessagingTemplate.class);
        SimpMessagingTemplate brokerInstanceB = mock(SimpMessagingTemplate.class);
        ClusterStompRedisSubscriber subscriberA = new ClusterStompRedisSubscriber(brokerInstanceA, objectMapper);
        ClusterStompRedisSubscriber subscriberB = new ClusterStompRedisSubscriber(brokerInstanceB, objectMapper);

        List<String> redisWireMessages = new CopyOnWriteArrayList<>();
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        AtomicBoolean redisAvailable = new AtomicBoolean(true);

        doAnswer(inv -> {
            if (!redisAvailable.get()) {
                throw new RedisConnectionFailureException("Redis cluster unreachable");
            }
            String channel = inv.getArgument(0);
            String body = inv.getArgument(1);
            redisWireMessages.add(body);
            DefaultMessage wireMsg = new DefaultMessage(
                    channel.getBytes(StandardCharsets.UTF_8),
                    body.getBytes(StandardCharsets.UTF_8)
            );
            subscriberA.onMessage(wireMsg, null);
            subscriberB.onMessage(wireMsg, null);
            return null;
        }).when(redisTemplate).convertAndSend(eq(SportsWebSocketRedisConfig.STOMP_BROADCAST_CHANNEL), anyString());

        ClusterStompRedisPublisher publisher =
                new ClusterStompRedisPublisher(redisTemplate, brokerInstanceA, objectMapper);

        publisher.publishTopic("/topic/user/42/notifications", Map.of("title", "Invoice Due"));
        publisher.publishToUser("42", "/queue/auction/bid-result", Map.of("accepted", true));

        assertThat(redisWireMessages).hasSize(2);
        verify(brokerInstanceA).convertAndSend(eq("/topic/user/42/notifications"), any(JsonNode.class));
        verify(brokerInstanceB).convertAndSend(eq("/topic/user/42/notifications"), any(JsonNode.class));
        verify(brokerInstanceA).convertAndSendToUser(eq("42"), eq("/queue/auction/bid-result"), any(JsonNode.class));
        verify(brokerInstanceB).convertAndSendToUser(eq("42"), eq("/queue/auction/bid-result"), any(JsonNode.class));

        // Redis outage degrades cleanly to local broker on instance A
        redisAvailable.set(false);
        publisher.publishTopic("/topic/community/100/emergency/sos", Map.of("severity", "CRITICAL"));
        verify(brokerInstanceA).convertAndSend(eq("/topic/community/100/emergency/sos"), any(Map.class));
        verify(brokerInstanceB, never()).convertAndSend(eq("/topic/community/100/emergency/sos"), any(Object.class));

        // When external STOMP relay is enabled, Redis fan-out is bypassed in favor of direct relay send
        redisAvailable.set(true);
        ReflectionTestUtils.setField(publisher, "relayEnabled", true);
        publisher.publishTopic("/topic/community/100/gate/events", Map.of("gateId", 1));
        assertThat(redisWireMessages).hasSize(2);
        verify(brokerInstanceA).convertAndSend(eq("/topic/community/100/gate/events"), any(Map.class));
    }
}
