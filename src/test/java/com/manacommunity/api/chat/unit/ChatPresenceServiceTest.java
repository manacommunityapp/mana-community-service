package com.manacommunity.api.chat.unit;

import com.manacommunity.api.dto.chat.ChatPresenceResponse;
import com.manacommunity.api.service.ChatPresenceService;
import com.manacommunity.platform.websocket.ChatPresenceRedisPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Chat Presence Service Unit Tests (Redis TTL + Dead Phone Detection)")
class ChatPresenceServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private ZSetOperations<String, String> zSetOps;

    @Mock
    private ChatPresenceRedisPublisher publisher;

    private AtomicReference<Instant> currentTime;
    private Clock mutableClock;
    private ChatPresenceService presenceService;

    @BeforeEach
    void setUp() {
        currentTime = new AtomicReference<>(Instant.parse("2026-12-08T10:00:00Z"));
        mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentTime.get();
            }
        };
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(redisTemplate.opsForZSet()).thenReturn(zSetOps);
        presenceService = new ChatPresenceService(redisTemplate, publisher, mutableClock);
    }

    @Test
    @DisplayName("Heartbeat refreshes 30s TTL and publishes online transition only when coming online")
    void heartbeatRefreshesTtlAndPublishesOnlyOnTransition() {
        when(redisTemplate.hasKey("chat:presence:online:42")).thenReturn(false, true);

        ChatPresenceResponse first = presenceService.recordHeartbeat(42L);
        ChatPresenceResponse second = presenceService.recordHeartbeat(42L);

        assertThat(first.isOnline()).isTrue();
        assertThat(second.isOnline()).isTrue();

        verify(valueOps, times(2)).set("chat:presence:online:42", "1", ChatPresenceService.ONLINE_TTL);
        verify(valueOps, times(2)).set(
                eq("chat:presence:last_seen:42"),
                eq(String.valueOf(currentTime.get().toEpochMilli())),
                eq(ChatPresenceService.LAST_SEEN_RETENTION)
        );
        verify(zSetOps, times(2)).add(
                eq(ChatPresenceService.EXPIRATIONS_ZSET_KEY),
                eq("42"),
                anyDouble()
        );
        verify(publisher, times(1)).publishPresence(argThat(p -> p.userId().equals(42L) && p.isOnline()));
    }

    @Test
    @DisplayName("Dead phone (30s TTL expiry) is detected by sweeper and publishes Last Seen time")
    void sweeperDetectsExpiredTtlAndPublishesLastSeen() {
        Instant lastHeartbeat = currentTime.get();
        when(zSetOps.rangeByScore(
                eq(ChatPresenceService.EXPIRATIONS_ZSET_KEY),
                eq(0.0),
                anyDouble()
        )).thenReturn(Set.of("42"));
        when(redisTemplate.hasKey("chat:presence:online:42")).thenReturn(false);
        when(valueOps.get("chat:presence:last_seen:42"))
                .thenReturn(String.valueOf(lastHeartbeat.toEpochMilli()));

        currentTime.set(lastHeartbeat.plusSeconds(31));
        int expired = presenceService.sweepExpiredPresence();

        assertThat(expired).isEqualTo(1);
        verify(zSetOps).remove(ChatPresenceService.EXPIRATIONS_ZSET_KEY, "42");
        verify(publisher).publishPresence(new ChatPresenceResponse(42L, false, lastHeartbeat));
    }

    @Test
    @DisplayName("Clean disconnect deletes online key immediately and publishes offline + lastSeenAt")
    void markOfflinePublishesImmediately() {
        Instant lastSeen = currentTime.get();
        when(redisTemplate.hasKey("chat:presence:online:42")).thenReturn(true);
        when(valueOps.get("chat:presence:last_seen:42"))
                .thenReturn(String.valueOf(lastSeen.toEpochMilli()));

        ChatPresenceResponse resp = presenceService.markOffline(42L);

        assertThat(resp.isOnline()).isFalse();
        assertThat(resp.lastSeenAt()).isEqualTo(lastSeen);
        verify(redisTemplate).delete("chat:presence:online:42");
        verify(zSetOps).remove(ChatPresenceService.EXPIRATIONS_ZSET_KEY, "42");
        verify(publisher).publishPresence(new ChatPresenceResponse(42L, false, lastSeen));
    }

    @Test
    @DisplayName("Batch presence lookup reads online and lastSeen keys for multiple users")
    void batchPresenceLookupWorks() {
        Instant t1 = currentTime.get();
        Instant t2 = t1.minusSeconds(120);
        when(valueOps.multiGet(List.of("chat:presence:online:1", "chat:presence:online:2")))
                .thenReturn(java.util.Arrays.asList("1", null));
        when(valueOps.multiGet(List.of("chat:presence:last_seen:1", "chat:presence:last_seen:2")))
                .thenReturn(List.of(String.valueOf(t1.toEpochMilli()), String.valueOf(t2.toEpochMilli())));

        Map<Long, ChatPresenceResponse> map = presenceService.getPresenceMap(List.of(1L, 2L));

        assertThat(map.get(1L).isOnline()).isTrue();
        assertThat(map.get(1L).lastSeenAt()).isEqualTo(t1);
        assertThat(map.get(2L).isOnline()).isFalse();
        assertThat(map.get(2L).lastSeenAt()).isEqualTo(t2);
    }

    @Test
    @DisplayName("In-memory fallback expires presence after 30s without Redis")
    void inMemoryFallbackWorksWithoutRedis() {
        ChatPresenceService fallback = new ChatPresenceService(null, publisher, mutableClock);
        Instant t0 = currentTime.get();

        fallback.recordHeartbeat(7L);
        assertThat(fallback.getPresence(7L).isOnline()).isTrue();

        currentTime.set(t0.plusSeconds(31));
        assertThat(fallback.getPresence(7L).isOnline()).isFalse();
        assertThat(fallback.sweepExpiredPresence()).isEqualTo(1);
        verify(publisher).publishPresence(new ChatPresenceResponse(7L, false, t0));
    }
}
