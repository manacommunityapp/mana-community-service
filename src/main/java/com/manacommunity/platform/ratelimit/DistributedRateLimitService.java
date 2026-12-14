package com.manacommunity.platform.ratelimit;

import com.manacommunity.api.resilience.RedisResilienceGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Distributed rate limiter using Redis INCR+EXPIRE wrapped in a 3-state Redis circuit breaker.
 * Falls back to in-memory buckets in 0ms when Redis is down/OPEN — limits always apply.
 */
@Slf4j
@Service
public class DistributedRateLimitService {

    private final StringRedisTemplate redis;
    private final RateLimitConfig config;
    private final RedisResilienceGuard resilienceGuard;

    // Fallback in-memory buckets: key → {count, windowStart}
    private final ConcurrentHashMap<String, long[]> memoryBuckets = new ConcurrentHashMap<>();
    /** Above this many buckets, the finished ones are swept out, at most once a second. */
    private static final int SWEEP_ABOVE = 10_000;
    private volatile long lastSweep;

    public DistributedRateLimitService(@Autowired(required = false) StringRedisTemplate redis, RateLimitConfig config) {
        this(redis, config, null);
    }

    @Autowired
    public DistributedRateLimitService(
            @Autowired(required = false) StringRedisTemplate redis,
            RateLimitConfig config,
            @Autowired(required = false) RedisResilienceGuard resilienceGuard) {
        this.redis = redis;
        this.config = config;
        this.resilienceGuard = resilienceGuard != null ? resilienceGuard : new RedisResilienceGuard();
    }

    public RateLimitResult checkIpLimit(String ip, RateLimitType type) {
        return check("ip:" + sanitize(ip), type);
    }

    public RateLimitResult checkAccountLimit(String accountKey, RateLimitType type) {
        return check("acct:" + sanitize(accountKey), type);
    }

    /** Both IP and account must pass. Returns the more restrictive result. */
    public RateLimitResult check(String ip, String accountKey, RateLimitType type) {
        RateLimitResult ipResult  = checkIpLimit(ip, type);
        if (!ipResult.allowed()) return ipResult;
        RateLimitResult acctResult = checkAccountLimit(accountKey, type);
        return acctResult.allowed() ? ipResult : acctResult;
    }

    private RateLimitResult check(String subKey, RateLimitType type) {
        RateLimitConfig.EndpointLimit limit = config.forType(type);
        String key = "rl:" + type.name().toLowerCase() + ":" + subKey;
        if (redis == null || resilienceGuard.isCircuitOpen()) {
            return checkInMemory(key, limit);
        }
        RedisResilienceGuard.RedisCallResult<RateLimitResult> res = resilienceGuard.executeRedisWithStatus(() -> {
            Long count = redis.opsForValue().increment(key);
            if (count == null) count = 1L;
            if (count == 1L) {
                redis.expire(key, limit.windowSeconds(), TimeUnit.SECONDS);
            }
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            long resetAt = Instant.now().getEpochSecond() + (ttl != null && ttl > 0 ? ttl : limit.windowSeconds());
            int remaining = Math.max(0, limit.maxRequests() - count.intValue());
            return new RateLimitResult(count <= limit.maxRequests(), remaining, resetAt);
        });
        if (res.available() && res.value() != null) {
            return res.value();
        }
        return checkInMemory(key, limit);
    }

    private RateLimitResult checkInMemory(String key, RateLimitConfig.EndpointLimit limit) {
        long now = Instant.now().getEpochSecond();
        if (memoryBuckets.size() > SWEEP_ABOVE && now != lastSweep) {
            lastSweep = now;
            memoryBuckets.values().removeIf(b -> now - b[1] >= b[2]);
        }
        long[] bucket = memoryBuckets.compute(key, (k, existing) -> {
            if (existing == null || now - existing[1] >= limit.windowSeconds()) {
                return new long[]{1, now, limit.windowSeconds()};
            }
            existing[0]++;
            return existing;
        });
        long resetAt = bucket[1] + limit.windowSeconds();
        int remaining = Math.max(0, limit.maxRequests() - (int) bucket[0]);
        return new RateLimitResult(bucket[0] <= limit.maxRequests(), remaining, resetAt);
    }

    public int memoryBucketCount() {
        return memoryBuckets.size();
    }

    private static String sanitize(String value) {
        if (value == null) return "unknown";
        return value.replaceAll("[^a-zA-Z0-9.:_-]", "_");
    }

    public record RateLimitResult(boolean allowed, int remaining, long resetAtEpochSecond) {}
}
