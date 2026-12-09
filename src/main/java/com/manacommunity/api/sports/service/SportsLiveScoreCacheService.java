package com.manacommunity.api.sports.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.resilience.RedisResilienceGuard;
import com.manacommunity.api.sports.dto.SportsGenericMatchStateResponse;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse;
import com.manacommunity.api.sports.repository.SportsMatchEventOutboxRepository;
import com.manacommunity.api.sports.scheduler.SportsMatchEventOutbox;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

@Slf4j
@Service
public class SportsLiveScoreCacheService {

    private static final String KEY_PREFIX = "match:";
    private static final String LIVE_SUFFIX = ":live";
    private static final String SEQ_SUFFIX = ":seq";
    private static final Duration CACHE_TTL = Duration.ofHours(24);
    private static final Duration LOCAL_FRESH_TTL = Duration.ofSeconds(5);
    private static final Duration LOCAL_STALE_TTL = Duration.ofSeconds(60);

    private final StringRedisTemplate redisTemplate;
    private final SportsMatchEventOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final RedisResilienceGuard resilienceGuard;

    // In-memory fallback counters when Redis is unavailable
    private final ConcurrentHashMap<Long, AtomicLong> localSequenceCounters = new ConcurrentHashMap<>();

    public SportsLiveScoreCacheService(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            SportsMatchEventOutboxRepository outboxRepository,
            ObjectMapper objectMapper) {
        this(redisTemplate, outboxRepository, objectMapper, null);
    }

    @Autowired
    public SportsLiveScoreCacheService(
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            SportsMatchEventOutboxRepository outboxRepository,
            ObjectMapper objectMapper,
            @Autowired(required = false) RedisResilienceGuard resilienceGuard) {
        this.redisTemplate = redisTemplate;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
        this.resilienceGuard = resilienceGuard != null ? resilienceGuard : new RedisResilienceGuard();
    }

    private static String tenantPrefix() {
        Long communityId = com.manacommunity.api.config.tenant.TenantContext.getCommunityId();
        return communityId != null ? ("comm:" + communityId + ":") : "";
    }

    private static String buildLiveKey(Long matchId) {
        return tenantPrefix() + KEY_PREFIX + matchId + LIVE_SUFFIX;
    }

    private static String buildGenericLiveKey(Long matchId) {
        return tenantPrefix() + KEY_PREFIX + "generic:" + matchId + LIVE_SUFFIX;
    }

    private static String buildSeqKey(Long matchId) {
        return tenantPrefix() + KEY_PREFIX + matchId + SEQ_SUFFIX;
    }

    public SportsLiveMatchStateResponse getLiveSnapshot(Long matchId, Supplier<SportsLiveMatchStateResponse> dbLoader) {
        if (matchId == null) return null;
        String cacheKey = buildLiveKey(matchId);
        return getOrLoadSnapshot(cacheKey, SportsLiveMatchStateResponse.class, dbLoader,
                snapshot -> setLiveSnapshot(matchId, snapshot));
    }

    public void setLiveSnapshot(Long matchId, SportsLiveMatchStateResponse snapshot) {
        if (matchId == null || snapshot == null) return;
        String cacheKey = buildLiveKey(matchId);
        resilienceGuard.putLocal(cacheKey, snapshot, LOCAL_FRESH_TTL, LOCAL_STALE_TTL);
        writeSnapshotToRedis(cacheKey, snapshot, "matchId=" + matchId);
    }

    public long getNextSequence(Long matchId) {
        if (matchId == null) return 1L;
        String seqKey = buildSeqKey(matchId);

        if (redisTemplate != null && !resilienceGuard.isCircuitOpen()) {
            RedisResilienceGuard.RedisCallResult<Long> res = resilienceGuard.executeRedisWithStatus(() -> {
                Boolean exists = redisTemplate.hasKey(seqKey);
                if (Boolean.FALSE.equals(exists)) {
                    Long maxSeq = outboxRepository.findMaxSequenceNoByMatchId(matchId);
                    long initial = maxSeq != null ? maxSeq : 0L;
                    redisTemplate.opsForValue().set(seqKey, String.valueOf(initial), CACHE_TTL);
                }
                Long next = redisTemplate.opsForValue().increment(seqKey);
                return next != null ? next : 1L;
            });
            if (res.available() && res.value() != null) {
                return res.value();
            }
        }

        // In-memory fallback
        return localSequenceCounters.computeIfAbsent(matchId, id -> {
            Long maxSeq = outboxRepository.findMaxSequenceNoByMatchId(id);
            return new AtomicLong(maxSeq != null ? maxSeq : 0L);
        }).incrementAndGet();
    }

    public long getLatestSequence(Long matchId) {
        if (matchId == null) return 0L;
        String seqKey = buildSeqKey(matchId);
        if (redisTemplate != null && !resilienceGuard.isCircuitOpen()) {
            RedisResilienceGuard.RedisCallResult<String> res =
                    resilienceGuard.executeRedisWithStatus(() -> redisTemplate.opsForValue().get(seqKey));
            if (res.available() && res.value() != null && !res.value().isBlank()) {
                try {
                    return Long.parseLong(res.value().trim());
                } catch (NumberFormatException ignored) {}
            }
        }
        AtomicLong local = localSequenceCounters.get(matchId);
        if (local != null) {
            return local.get();
        }
        Long maxSeq = outboxRepository.findMaxSequenceNoByMatchId(matchId);
        return maxSeq != null ? maxSeq : 0L;
    }

    @Transactional
    public SportsMatchEventOutbox enqueuePendingOutbox(Long matchId, Long sequence, String eventType, Object payload) {
        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            payloadJson = "{}";
        }

        SportsMatchEventOutbox outbox = SportsMatchEventOutbox.builder()
                .matchId(matchId)
                .sequenceNo(sequence)
                .eventType(eventType)
                .payload(payloadJson)
                .status("PENDING")
                .publishedAt(null)
                .build();

        return outboxRepository.save(outbox);
    }

    @Transactional
    public SportsMatchEventOutbox recordOutboxEvent(Long matchId, Long sequence, String eventType, Object payload) {
        return enqueuePendingOutbox(matchId, sequence, eventType, payload);
    }

    public void invalidate(Long matchId) {
        if (matchId == null) return;
        String cacheKey = buildLiveKey(matchId);
        String genericCacheKey = buildGenericLiveKey(matchId);
        resilienceGuard.evictLocal(cacheKey);
        resilienceGuard.evictLocal(genericCacheKey);
        if (redisTemplate != null) {
            resilienceGuard.executeRedisVoid(() -> {
                redisTemplate.delete(cacheKey);
                redisTemplate.delete(genericCacheKey);
            });
        }
    }

    /**
     * Cleanup invoked when a match transitions to {@code COMPLETED}.
     *
     * <p>Deletes live score snapshots, enforces a bounded 24h TTL on the sequence counter
     * key so completed match keys never accumulate indefinitely in Redis, and clears the
     * in-memory fallback sequence counter for {@code matchId}.</p>
     */
    public void cleanupOnMatchCompleted(Long matchId) {
        if (matchId == null) return;
        invalidate(matchId);
        localSequenceCounters.remove(matchId);

        if (redisTemplate != null) {
            resilienceGuard.executeRedisVoid(() -> {
                String seqKey = buildSeqKey(matchId);
                if (Boolean.TRUE.equals(redisTemplate.hasKey(seqKey))) {
                    redisTemplate.expire(seqKey, CACHE_TTL);
                }
                log.debug("Cleaned up and applied 24h TTL on completed match keys matchId={}", matchId);
            });
        }
    }

    public SportsGenericMatchStateResponse getGenericLiveSnapshot(Long matchId, Supplier<SportsGenericMatchStateResponse> dbLoader) {
        if (matchId == null) return null;
        String cacheKey = buildGenericLiveKey(matchId);
        return getOrLoadSnapshot(cacheKey, SportsGenericMatchStateResponse.class, dbLoader,
                snapshot -> setGenericLiveSnapshot(matchId, snapshot));
    }

    public void setGenericLiveSnapshot(Long matchId, SportsGenericMatchStateResponse snapshot) {
        if (matchId == null || snapshot == null) return;
        String cacheKey = buildGenericLiveKey(matchId);
        resilienceGuard.putLocal(cacheKey, snapshot, LOCAL_FRESH_TTL, LOCAL_STALE_TTL);
        writeSnapshotToRedis(cacheKey, snapshot, "generic matchId=" + matchId);
    }

    public void invalidateGeneric(Long matchId) {
        if (matchId == null) return;
        String cacheKey = buildGenericLiveKey(matchId);
        resilienceGuard.evictLocal(cacheKey);
        if (redisTemplate != null) {
            resilienceGuard.executeRedisVoid(() -> redisTemplate.delete(cacheKey));
        }
    }

    private <T> T getOrLoadSnapshot(
            String cacheKey,
            Class<T> type,
            Supplier<T> dbLoader,
            Consumer<T> cacheWriter) {
        boolean skipRedis = redisTemplate == null || resilienceGuard.isCircuitOpen();
        if (!skipRedis) {
            RedisResilienceGuard.RedisCallResult<String> redisRes =
                    resilienceGuard.executeRedisWithStatus(() -> redisTemplate.opsForValue().get(cacheKey));
            if (redisRes.available()) {
                String cachedJson = redisRes.value();
                if (cachedJson != null && !cachedJson.isBlank()) {
                    try {
                        T parsed = objectMapper.readValue(cachedJson, type);
                        resilienceGuard.putLocal(cacheKey, parsed, LOCAL_FRESH_TTL, LOCAL_STALE_TTL);
                        return parsed;
                    } catch (Exception parseEx) {
                        log.warn("Corrupt JSON in Redis key {}, falling back to DB: {}", cacheKey, parseEx.getMessage());
                    }
                }
                T loaded = resilienceGuard.loadCoalescedFromDb(cacheKey, type, dbLoader);
                if (loaded != null) {
                    resilienceGuard.putLocal(cacheKey, loaded, LOCAL_FRESH_TTL, LOCAL_STALE_TTL);
                    cacheWriter.accept(loaded);
                }
                return loaded;
            }
        }

        // Redis is down or circuit OPEN: serve local L1 cache (0ms), or coalesce DB fallback under rate limit
        Optional<T> localFallback = resilienceGuard.getLocalStaleTolerant(cacheKey, type);
        if (localFallback.isPresent()) {
            return localFallback.get();
        }
        return resilienceGuard.loadCoalescedFromDb(cacheKey, type, dbLoader);
    }

    private void writeSnapshotToRedis(String cacheKey, Object snapshot, String label) {
        if (redisTemplate == null || resilienceGuard.isCircuitOpen()) {
            return;
        }
        final String json;
        try {
            json = objectMapper.writeValueAsString(snapshot);
        } catch (Exception e) {
            log.warn("Failed to serialize snapshot for {}: {}", label, e.getMessage());
            return;
        }
        resilienceGuard.executeRedisVoid(() -> {
            redisTemplate.opsForValue().set(cacheKey, json, CACHE_TTL);
            log.debug("Updated Redis snapshot for {}", label);
        });
    }
}
