package com.manacommunity.api.resilience;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.ErrorResponse;
import com.manacommunity.api.exception.GlobalExceptionHandler;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse;
import com.manacommunity.api.sports.repository.SportsMatchEventOutboxRepository;
import com.manacommunity.api.sports.service.SportsLiveScoreCacheService;
import com.manacommunity.platform.ratelimit.DistributedRateLimitService;
import com.manacommunity.platform.ratelimit.RateLimitConfig;
import com.manacommunity.platform.ratelimit.RateLimitType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Redis Cluster Outage & Cache Stampede Protection Tests")
class RedisResilienceAndStampedeTest {

    @Test
    @DisplayName("3-State Circuit Breaker opens after 5 consecutive failures, skips dead Redis in 0ms, and probes after 30s")
    void threeStateCircuitBreakerTransitionsCleanly() {
        AtomicLong nowMillis = new AtomicLong(1_000_000L);
        Clock clock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return Instant.ofEpochMilli(nowMillis.get()); }
        };

        RedisResilienceGuard guard = new RedisResilienceGuard(
                5, Duration.ofSeconds(30), 100, Duration.ofSeconds(5), Duration.ofSeconds(60), 50, clock);

        assertThat(guard.getCircuitState()).isEqualTo(GatewayCircuitBreaker.State.CLOSED);

        AtomicInteger redisInvocations = new AtomicInteger(0);
        // 5 consecutive Redis failures trip circuit OPEN
        for (int i = 0; i < 5; i++) {
            guard.executeRedisWithStatus(() -> {
                redisInvocations.incrementAndGet();
                throw new RedisConnectionFailureException("Connection refused");
            });
        }
        assertThat(guard.getCircuitState()).isEqualTo(GatewayCircuitBreaker.State.OPEN);
        assertThat(redisInvocations.get()).isEqualTo(5);

        // Next 20 calls skip Redis immediately in 0ms without invoking dead Redis
        for (int i = 0; i < 20; i++) {
            var res = guard.executeRedisWithStatus(() -> {
                redisInvocations.incrementAndGet();
                return "should-not-run";
            });
            assertThat(res.available()).isFalse();
        }
        assertThat(redisInvocations.get()).isEqualTo(5);

        // After 30 seconds -> transitions to HALF_OPEN; failing probe re-opens for another 30s
        nowMillis.addAndGet(30_000L);
        assertThat(guard.getCircuitState()).isEqualTo(GatewayCircuitBreaker.State.HALF_OPEN);
        guard.executeRedisWithStatus(() -> {
            redisInvocations.incrementAndGet();
            throw new RedisConnectionFailureException("Still down");
        });
        assertThat(redisInvocations.get()).isEqualTo(6);
        assertThat(guard.getCircuitState()).isEqualTo(GatewayCircuitBreaker.State.OPEN);

        // Wait another 30s -> HALF_OPEN probe succeeds -> returns CLOSED
        nowMillis.addAndGet(30_000L);
        assertThat(guard.getCircuitState()).isEqualTo(GatewayCircuitBreaker.State.HALF_OPEN);
        var recovery = guard.executeRedisWithStatus(() -> {
            redisInvocations.incrementAndGet();
            return "PONG";
        });
        assertThat(recovery.available()).isTrue();
        assertThat(recovery.value()).isEqualTo("PONG");
        assertThat(guard.getCircuitState()).isEqualTo(GatewayCircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("A caller arriving just after a load finishes reuses it instead of querying again")
    void lateCallerReusesTheValueJustLoadedWhileCircuitIsOpen() {
        RedisResilienceGuard guard = new RedisResilienceGuard(
                5, Duration.ofSeconds(30), 500, Duration.ofSeconds(5), Duration.ofSeconds(60), 10, Clock.systemUTC());
        for (int i = 0; i < 5; i++) {
            guard.executeRedisWithStatus(() -> {
                throw new RedisConnectionFailureException("Redis down");
            });
        }
        assertThat(guard.isCircuitOpen()).isTrue();
        AtomicInteger dbLoads = new AtomicInteger();

        String first = guard.loadCoalescedFromDb("key", String.class, () -> "load " + dbLoads.incrementAndGet());
        String late = guard.loadCoalescedFromDb("key", String.class, () -> "load " + dbLoads.incrementAndGet());

        assertThat(first).isEqualTo("load 1");
        assertThat(late).isEqualTo("load 1");
        assertThat(dbLoads.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("Local memory cache serves live snapshots with zero Redis/DB calls during OPEN circuit, and singleflight + rate limit block DB stampede with 503")
    void localCacheSingleflightAndRateLimitPreventStampede() throws Exception {
        AtomicLong nowMillis = new AtomicLong(5_000_000L);
        Clock clock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return Instant.ofEpochMilli(nowMillis.get()); }
        };

        RedisResilienceGuard guard = new RedisResilienceGuard(
                5, Duration.ofSeconds(30), 500, Duration.ofSeconds(5), Duration.ofSeconds(60), 2, clock);

        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis cluster down"));

        SportsMatchEventOutboxRepository outboxRepo = mock(SportsMatchEventOutboxRepository.class);
        SportsLiveScoreCacheService cacheService = new SportsLiveScoreCacheService(
                redisTemplate, outboxRepo, new ObjectMapper(), guard);

        // Warm match 101 locally before/during outage
        SportsLiveMatchStateResponse warmSnapshot = SportsLiveMatchStateResponse.builder()
                .matchId(101L)
                .status("LIVE")
                .teamAId(1L)
                .teamAName("Alpha")
                .teamBId(2L)
                .teamBName("Beta")
                .currentInnings(1)
                .target(120)
                .build();
        cacheService.setLiveSnapshot(101L, warmSnapshot);

        // Trigger 5 failures via distinct missing key -> trips circuit OPEN
        for (int i = 0; i < 5; i++) {
            nowMillis.addAndGet(1_000L);
            cacheService.getLiveSnapshot(200L + i, () -> warmSnapshot);
        }
        assertThat(guard.isCircuitOpen()).isTrue();
        verify(valueOps, times(5)).get(anyString());

        // Match 101 read during OPEN circuit skips Redis AND skips DB (served from local L1 memory!)
        AtomicInteger dbLoads = new AtomicInteger(0);
        SportsLiveMatchStateResponse l1Hit = cacheService.getLiveSnapshot(101L, () -> {
            dbLoads.incrementAndGet();
            return warmSnapshot;
        });
        assertThat(l1Hit).isNotNull();
        assertThat(dbLoads.get()).isZero();
        verify(valueOps, times(5)).get(anyString());

        // Advance past previous 1s bucket; singleflight ensures 8 concurrent callers for cold match 301 trigger ONLY 1 DB call
        nowMillis.addAndGet(2_000L);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            CountDownLatch startGate = new CountDownLatch(1);
            CountDownLatch dbEntered = new CountDownLatch(1);
            CountDownLatch releaseDb = new CountDownLatch(1);
            AtomicInteger coldDbCalls = new AtomicInteger(0);

            List<Future<SportsLiveMatchStateResponse>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit((Callable<SportsLiveMatchStateResponse>) () -> {
                    startGate.await(5, TimeUnit.SECONDS);
                    return cacheService.getLiveSnapshot(301L, () -> {
                        coldDbCalls.incrementAndGet();
                        dbEntered.countDown();
                        try {
                            releaseDb.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException ignored) {}
                        return warmSnapshot;
                    });
                }));
            }
            startGate.countDown();
            assertThat(dbEntered.await(5, TimeUnit.SECONDS)).isTrue();
            releaseDb.countDown();
            for (Future<SportsLiveMatchStateResponse> f : futures) {
                assertThat(f.get(5, TimeUnit.SECONDS)).isNotNull();
            }
            assertThat(coldDbCalls.get()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        // Same 1s window has limit=2; match 302 succeeds (2nd permit), match 303 rejects immediately with 503
        assertThat(cacheService.getLiveSnapshot(302L, () -> warmSnapshot)).isNotNull();
        assertThatThrownBy(() -> cacheService.getLiveSnapshot(303L, () -> warmSnapshot))
                .isInstanceOf(RedisFallbackOverloadedException.class);
    }

    @Test
    @DisplayName("DistributedRateLimitService uses in-memory fallback immediately when Redis circuit is OPEN and GlobalExceptionHandler returns 503")
    void rateLimiterSkipsOpenCircuitAndHandlerReturns503() {
        RedisResilienceGuard guard = new RedisResilienceGuard(
                5, Duration.ofSeconds(30), 100, Duration.ofSeconds(5), Duration.ofSeconds(60), 50, Clock.systemUTC());
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.increment(anyString())).thenThrow(new RedisConnectionFailureException("Redis unreachable"));

        RateLimitConfig config = new RateLimitConfig();
        DistributedRateLimitService rateLimiter = new DistributedRateLimitService(redisTemplate, config, guard);

        for (int i = 0; i < 5; i++) {
            assertThat(rateLimiter.checkIpLimit("10.0.0." + i, RateLimitType.DEFAULT).allowed()).isTrue();
        }
        assertThat(guard.isCircuitOpen()).isTrue();

        // Subsequent calls fail over to in-memory without invoking Redis
        rateLimiter.checkIpLimit("10.0.0.99", RateLimitType.DEFAULT);
        verify(valueOps, times(5)).increment(anyString());

        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/tournament/match/99/live");
        ResponseEntity<ErrorResponse> resp = handler.handleRedisFallbackOverloaded(
                new RedisFallbackOverloadedException("busy"), req);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getStatus()).isEqualTo(503);
        assertThat(resp.getBody().getError()).isEqualTo("SERVER_BUSY");
    }
}
