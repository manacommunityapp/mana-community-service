package com.manacommunity.api.iot.edge.service;

import com.manacommunity.api.iot.edge.entity.BarrierValidationCache;
import com.manacommunity.api.iot.edge.repository.BarrierValidationCacheRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class BarrierAccessService {

    private final BarrierValidationCacheRepository cacheRepository;

    private static final Duration CLOUD_TIMEOUT = Duration.ofMillis(200);
    private static final Duration CACHE_TTL = Duration.ofHours(24);
    private static final Duration VALIDATION_BUDGET = Duration.ofMillis(300);

    private final ConcurrentHashMap<String, BarrierDecision> localHotCache = new ConcurrentHashMap<>();
    private final ExecutorService validationExecutor = Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors());

    public BarrierDecision validateAccess(Long communityId, String credentialType, String credentialValue) {
        long startNanos = System.nanoTime();
        String cacheKey = communityId + ":" + credentialType + ":" + credentialValue;

        BarrierDecision hotCacheHit = localHotCache.get(cacheKey);
        if (hotCacheHit != null && hotCacheHit.validUntil().isAfter(Instant.now())) {
            long elapsed = (System.nanoTime() - startNanos) / 1_000_000;
            log.debug("Hot cache hit for {} in {}ms", cacheKey, elapsed);
            return hotCacheHit.withLatency(elapsed);
        }

        Future<BarrierDecision> cloudFuture = validationExecutor.submit(
                () -> performCloudValidation(communityId, credentialType, credentialValue));

        try {
            BarrierDecision cloudResult = cloudFuture.get(CLOUD_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            localHotCache.put(cacheKey, cloudResult);
            updateDbCache(communityId, credentialType, credentialValue, cloudResult);

            long elapsed = (System.nanoTime() - startNanos) / 1_000_000;
            log.debug("Cloud validation for {} in {}ms", cacheKey, elapsed);
            return cloudResult.withLatency(elapsed);

        } catch (TimeoutException e) {
            cloudFuture.cancel(true);
            log.warn("Cloud validation timeout for {}, falling back to cache", cacheKey);
            return fallbackToCache(communityId, credentialType, credentialValue, startNanos);

        } catch (Exception e) {
            log.warn("Cloud validation failed for {}: {}, falling back to cache", cacheKey, e.getMessage());
            return fallbackToCache(communityId, credentialType, credentialValue, startNanos);
        }
    }

    private BarrierDecision performCloudValidation(Long communityId, String credentialType, String credentialValue) {
        // No authoritative resident/vehicle authorization provider is configured in
        // this service. Treat that as an unavailable cloud check so validateAccess
        // falls back to an explicitly synchronized cache entry or HOLD.
        throw new IllegalStateException("Barrier authorization provider is not configured");
    }

    private BarrierDecision fallbackToCache(Long communityId, String credentialType,
                                             String credentialValue, long startNanos) {
        Optional<BarrierValidationCache> cached = cacheRepository
                .findByCommunityIdAndCredentialTypeAndCredentialValue(communityId, credentialType, credentialValue);

        if (cached.isPresent() && cached.get().getValidUntil().isAfter(Instant.now())) {
            BarrierValidationCache entry = cached.get();
            long elapsed = (System.nanoTime() - startNanos) / 1_000_000;
            log.info("DB cache fallback for {}:{} → {} in {}ms", credentialType, credentialValue, entry.getAction(), elapsed);
            return new BarrierDecision(entry.getAction(), entry.getResidentName(), entry.getFlatNo(),
                    false, entry.getValidUntil(), elapsed);
        }

        long elapsed = (System.nanoTime() - startNanos) / 1_000_000;
        log.warn("No cache for {}:{} — HOLD (unknown credential)", credentialType, credentialValue);
        return new BarrierDecision("HOLD", null, null, false, Instant.now(), elapsed);
    }

    @Transactional
    public void syncCacheForCommunity(Long communityId, List<CacheEntry> entries) {
        if (communityId == null || communityId <= 0) {
            throw new IllegalArgumentException("A valid community is required for cache synchronization");
        }
        if (entries == null) {
            throw new IllegalArgumentException("Cache entries are required");
        }

        // A sync is a full snapshot. Revoke entries omitted from the latest snapshot
        // from both caches before installing the refreshed grants.
        cacheRepository.deleteByCommunityId(communityId);
        String communityKeyPrefix = communityId + ":";
        localHotCache.keySet().removeIf(key -> key.startsWith(communityKeyPrefix));

        for (CacheEntry entry : entries) {
            if (entry == null) {
                throw new IllegalArgumentException("Cache entries cannot contain null items");
            }
            String action = entry.action() == null ? "" : entry.action().trim().toUpperCase(java.util.Locale.ROOT);
            if (!"OPEN".equals(action) && !"HOLD".equals(action)) {
                throw new IllegalArgumentException("Cache action must be OPEN or HOLD");
            }
            Optional<BarrierValidationCache> existing = cacheRepository
                    .findByCommunityIdAndCredentialTypeAndCredentialValue(
                            communityId, entry.credentialType(), entry.credentialValue());

            BarrierValidationCache cache = existing.orElse(BarrierValidationCache.builder()
                    .communityId(communityId)
                    .credentialType(entry.credentialType())
                    .credentialValue(entry.credentialValue())
                    .build());

            cache.setResidentName(entry.residentName());
            cache.setFlatNo(entry.flatNo());
            cache.setAction(action);
            cache.setValidUntil(Instant.now().plus(CACHE_TTL));
            cache.setSyncedAt(Instant.now());

            cacheRepository.save(cache);

            String cacheKey = communityId + ":" + entry.credentialType() + ":" + entry.credentialValue();
            localHotCache.put(cacheKey, new BarrierDecision(action, entry.residentName(),
                    entry.flatNo(), true, Instant.now().plus(CACHE_TTL), 0));
        }
        log.info("Synced {} cache entries for community {}", entries.size(), communityId);
    }

    private void updateDbCache(Long communityId, String credentialType, String credentialValue,
                                BarrierDecision decision) {
        try {
            Optional<BarrierValidationCache> existing = cacheRepository
                    .findByCommunityIdAndCredentialTypeAndCredentialValue(communityId, credentialType, credentialValue);

            BarrierValidationCache cache = existing.orElse(BarrierValidationCache.builder()
                    .communityId(communityId)
                    .credentialType(credentialType)
                    .credentialValue(credentialValue)
                    .build());

            cache.setResidentName(decision.residentName());
            cache.setFlatNo(decision.flatNo());
            cache.setAction(decision.action());
            cache.setValidUntil(decision.validUntil());
            cache.setSyncedAt(Instant.now());

            cacheRepository.save(cache);
        } catch (Exception e) {
            log.warn("Failed to update DB cache for {}:{}: {}", credentialType, credentialValue, e.getMessage());
        }
    }

    @Transactional
    public void purgeExpiredCache() {
        cacheRepository.deleteByValidUntilBefore(Instant.now());
    }

    public CacheStats getCacheStats(Long communityId) {
        long dbEntries = cacheRepository.countByCommunityId(communityId);
        long hotEntries = localHotCache.entrySet().stream()
                .filter(e -> e.getKey().startsWith(communityId + ":"))
                .count();
        return new CacheStats(dbEntries, hotEntries);
    }

    public record BarrierDecision(String action, String residentName, String flatNo,
                                   boolean cloudVerified, Instant validUntil, long latencyMs) {
        public BarrierDecision withLatency(long ms) {
            return new BarrierDecision(action, residentName, flatNo, cloudVerified, validUntil, ms);
        }
    }

    public record CacheEntry(
            @NotBlank @Size(max = 20) String credentialType,
            @NotBlank @Size(max = 100) String credentialValue,
            @Size(max = 100) String residentName,
            @Size(max = 20) String flatNo,
            @NotBlank @Pattern(regexp = "(?i)OPEN|HOLD") String action) {}

    public record CacheStats(long dbCacheEntries, long hotCacheEntries) {}
}
