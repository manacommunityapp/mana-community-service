package com.manacommunity.api.resilience;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Guards Redis cache/rate-limit operations and protects PostgreSQL from Cache Stampedes
 * when a full Redis cluster outage occurs:
 * <ol>
 *   <li>3-State Circuit Breaker (CLOSED -> OPEN after 5 consecutive failures -> HALF_OPEN after 30s).</li>
 *   <li>Bounded in-app L1 memory cache (serves fresh &amp; stale-tolerant reads while Redis is OPEN).</li>
 *   <li>Per-key singleflight coalescing so concurrent cache misses share one DB query.</li>
 *   <li>In-app local DB fallback rate limiter that fails fast with HTTP 503 instead of exhausting HikariCP.</li>
 * </ol>
 */
@Slf4j
@Component
public class RedisResilienceGuard {

    public static final int DEFAULT_FAILURE_THRESHOLD = 5;
    public static final Duration DEFAULT_OPEN_COOLDOWN = Duration.ofSeconds(30);
    public static final int DEFAULT_MAX_LOCAL_ENTRIES = 2_000;
    public static final Duration DEFAULT_LOCAL_FRESH_TTL = Duration.ofSeconds(5);
    public static final Duration DEFAULT_LOCAL_STALE_TTL = Duration.ofSeconds(60);
    public static final int DEFAULT_DB_FALLBACK_MAX_RPS = 50;

    private final GatewayCircuitBreaker circuitBreaker;
    private final int maxLocalEntries;
    private final Duration defaultFreshTtl;
    private final Duration defaultStaleTtl;
    private final int dbFallbackMaxPerSecond;
    private final Clock clock;

    private final ConcurrentHashMap<String, LocalCacheEntry> localCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CompletableFuture<Object>> inflightLoads = new ConcurrentHashMap<>();

    private long rateWindowSecond = -1L;
    private final AtomicInteger rateWindowCount = new AtomicInteger(0);

    @Autowired
    public RedisResilienceGuard(
            @Value("${app.redis.resilience.failure-threshold:5}") int failureThreshold,
            @Value("${app.redis.resilience.open-cooldown-seconds:30}") long openCooldownSeconds,
            @Value("${app.redis.resilience.local-cache-max-entries:2000}") int maxLocalEntries,
            @Value("${app.redis.resilience.local-fresh-ttl-seconds:5}") long freshTtlSeconds,
            @Value("${app.redis.resilience.local-stale-ttl-seconds:60}") long staleTtlSeconds,
            @Value("${app.redis.resilience.db-fallback-max-rps:50}") int dbFallbackMaxPerSecond) {
        this(
                failureThreshold,
                Duration.ofSeconds(Math.max(1, openCooldownSeconds)),
                maxLocalEntries,
                Duration.ofSeconds(Math.max(1, freshTtlSeconds)),
                Duration.ofSeconds(Math.max(1, staleTtlSeconds)),
                dbFallbackMaxPerSecond,
                Clock.systemUTC()
        );
    }

    public RedisResilienceGuard() {
        this(
                DEFAULT_FAILURE_THRESHOLD,
                DEFAULT_OPEN_COOLDOWN,
                DEFAULT_MAX_LOCAL_ENTRIES,
                DEFAULT_LOCAL_FRESH_TTL,
                DEFAULT_LOCAL_STALE_TTL,
                DEFAULT_DB_FALLBACK_MAX_RPS,
                Clock.systemUTC()
        );
    }

    public RedisResilienceGuard(
            int failureThreshold,
            Duration openCooldown,
            int maxLocalEntries,
            Duration defaultFreshTtl,
            Duration defaultStaleTtl,
            int dbFallbackMaxPerSecond,
            Clock clock) {
        this.circuitBreaker = new GatewayCircuitBreaker(
                "redis-cluster",
                Math.max(2, failureThreshold),
                100.0,
                openCooldown != null ? openCooldown : DEFAULT_OPEN_COOLDOWN,
                1,
                clock != null ? clock : Clock.systemUTC()
        );
        this.maxLocalEntries = Math.max(16, maxLocalEntries);
        this.defaultFreshTtl = defaultFreshTtl != null ? defaultFreshTtl : DEFAULT_LOCAL_FRESH_TTL;
        this.defaultStaleTtl = defaultStaleTtl != null ? defaultStaleTtl : DEFAULT_LOCAL_STALE_TTL;
        this.dbFallbackMaxPerSecond = Math.max(1, dbFallbackMaxPerSecond);
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public GatewayCircuitBreaker.State getCircuitState() {
        return circuitBreaker.getState();
    }

    public boolean isCircuitOpen() {
        return circuitBreaker.getState() == GatewayCircuitBreaker.State.OPEN;
    }

    /**
     * Executes a Redis read/write inside the 3-state circuit breaker.
     * When OPEN, skips Redis in 0ms without blocking application threads.
     * Returns {@link Optional#empty()} if skipped or if Redis raised a failure.
     */
    public <T> Optional<T> executeRedis(Supplier<T> redisOp) {
        try {
            return Optional.ofNullable(circuitBreaker.execute(redisOp));
        } catch (GatewayCircuitBreaker.CircuitOpenException openEx) {
            return Optional.empty();
        } catch (RuntimeException ex) {
            log.warn("Redis operation failed (circuit state={}): {}", circuitBreaker.getState(), ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Executes a Redis void operation inside the 3-state circuit breaker.
     */
    public void executeRedisVoid(Runnable redisOp) {
        executeRedis(() -> {
            redisOp.run();
            return Boolean.TRUE;
        });
    }

    /**
     * Variant of {@link #executeRedis(Supplier)} preserving checked failures vs circuit open
     * for callers that distinguish null-return from outage (e.g. rate limiters).
     */
    public <T> RedisCallResult<T> executeRedisWithStatus(Supplier<T> redisOp) {
        try {
            return new RedisCallResult<>(true, circuitBreaker.execute(redisOp), null);
        } catch (GatewayCircuitBreaker.CircuitOpenException openEx) {
            return new RedisCallResult<>(false, null, openEx);
        } catch (RuntimeException ex) {
            log.warn("Redis operation failed (circuit state={}): {}", circuitBreaker.getState(), ex.getMessage());
            return new RedisCallResult<>(false, null, ex);
        }
    }

    public void putLocal(String key, Object value) {
        putLocal(key, value, defaultFreshTtl, defaultStaleTtl);
    }

    public void putLocal(String key, Object value, Duration freshTtl, Duration staleTtl) {
        if (key == null || value == null) return;
        long now = clock.millis();
        long freshUntil = now + (freshTtl != null ? freshTtl.toMillis() : defaultFreshTtl.toMillis());
        long effectiveStaleMs = Math.max(
                freshTtl != null ? freshTtl.toMillis() : defaultFreshTtl.toMillis(),
                staleTtl != null ? staleTtl.toMillis() : defaultStaleTtl.toMillis()
        );
        long staleUntil = now + effectiveStaleMs;

        if (localCache.size() >= maxLocalEntries) {
            evictExpiredOrOldest(now);
        }
        localCache.put(key, new LocalCacheEntry(value, freshUntil, staleUntil));
    }

    @SuppressWarnings("unchecked")
    public <T> Optional<T> getLocalFresh(String key, Class<T> type) {
        return getLocal(key, type, false);
    }

    @SuppressWarnings("unchecked")
    public <T> Optional<T> getLocalStaleTolerant(String key, Class<T> type) {
        return getLocal(key, type, true);
    }

    @SuppressWarnings("unchecked")
    private <T> Optional<T> getLocal(String key, Class<T> type, boolean allowStale) {
        if (key == null) return Optional.empty();
        LocalCacheEntry entry = localCache.get(key);
        if (entry == null) return Optional.empty();

        long now = clock.millis();
        long limit = allowStale ? entry.staleUntilMillis() : entry.freshUntilMillis();
        if (now > limit) {
            if (allowStale) {
                localCache.remove(key, entry);
            }
            return Optional.empty();
        }
        Object value = entry.value();
        if (type == null || type.isInstance(value)) {
            return Optional.ofNullable((T) value);
        }
        return Optional.empty();
    }

    public void evictLocal(String key) {
        if (key != null) {
            localCache.remove(key);
        }
    }

    public void clearLocal() {
        localCache.clear();
    }

    /**
     * Local in-app per-second rate limiter protecting PostgreSQL during Redis outages or cold misses.
     */
    public synchronized boolean tryAcquireDbFallbackPermit() {
        long currentSecond = Math.floorDiv(clock.millis(), 1000L);
        if (currentSecond != rateWindowSecond) {
            rateWindowSecond = currentSecond;
            rateWindowCount.set(0);
        }
        if (rateWindowCount.get() >= dbFallbackMaxPerSecond) {
            return false;
        }
        rateWindowCount.incrementAndGet();
        return true;
    }

    public void requireDbFallbackPermitOrThrow() {
        if (!tryAcquireDbFallbackPermit()) {
            throw new RedisFallbackOverloadedException(
                    "Server busy while recovering cache capacity. Please retry shortly.");
        }
    }

    /**
     * Coalesces concurrent cold cache misses for the same {@code key} (singleflight)
     * and enforces the local DB rate limiter before invoking {@code dbLoader}.
     */
    @SuppressWarnings("unchecked")
    public <T> T loadCoalescedFromDb(String key, Class<T> type, Supplier<T> dbLoader) {
        if (key == null) {
            requireDbFallbackPermitOrThrow();
            return dbLoader.get();
        }

        CompletableFuture<Object> leaderFuture = new CompletableFuture<>();
        CompletableFuture<Object> existing = inflightLoads.putIfAbsent(key, leaderFuture);
        if (existing != null) {
            try {
                Object joined = existing.join();
                return type != null && joined != null && type.isInstance(joined)
                        ? (T) joined
                        : (T) joined;
            } catch (CompletionException ce) {
                if (ce.getCause() instanceof RuntimeException re) {
                    throw re;
                }
                throw new RuntimeException(ce.getCause());
            }
        }

        try {
            // A caller that missed the local cache just before the previous load finished gets here
            // as a new leader. With Redis out, that freshly loaded value is the answer.
            if (isCircuitOpen()) {
                Optional<T> justLoaded = getLocalFresh(key, type);
                if (justLoaded.isPresent()) {
                    leaderFuture.complete(justLoaded.get());
                    return justLoaded.get();
                }
            }
            requireDbFallbackPermitOrThrow();
            T loaded = dbLoader.get();
            if (loaded != null) {
                putLocal(key, loaded);
            }
            leaderFuture.complete(loaded);
            return loaded;
        } catch (RuntimeException ex) {
            leaderFuture.completeExceptionally(ex);
            throw ex;
        } catch (Throwable err) {
            leaderFuture.completeExceptionally(err);
            throw new RuntimeException(err);
        } finally {
            inflightLoads.remove(key, leaderFuture);
        }
    }

    private void evictExpiredOrOldest(long now) {
        Iterator<Map.Entry<String, LocalCacheEntry>> it = localCache.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().staleUntilMillis() < now) {
                it.remove();
            }
        }
        if (localCache.size() >= maxLocalEntries) {
            Iterator<String> keyIt = localCache.keySet().iterator();
            int removed = 0;
            int targetRemove = Math.max(1, maxLocalEntries / 10);
            while (keyIt.hasNext() && removed < targetRemove) {
                keyIt.next();
                keyIt.remove();
                removed++;
            }
        }
    }

    public record LocalCacheEntry(Object value, long freshUntilMillis, long staleUntilMillis) {}

    public record RedisCallResult<T>(boolean available, T value, RuntimeException error) {
        public RedisCallResult(boolean available, T value) {
            this(available, value, null);
        }
    }
}
