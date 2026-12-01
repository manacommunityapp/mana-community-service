package com.manacommunity.api.partnerapi.service;

import com.manacommunity.api.partnerapi.entity.PartnerApiUsageDaily;
import com.manacommunity.api.partnerapi.entity.PartnerWebhookKey;
import com.manacommunity.api.partnerapi.repository.PartnerApiUsageDailyRepository;
import com.manacommunity.api.partnerapi.repository.PartnerWebhookKeyRepository;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Enforces partner API key scopes, persistent daily quotas, community boundaries,
 * sandbox isolation, and provides a safe developer sandbox simulator.
 */
@Service
@RequiredArgsConstructor
public class PartnerApiGovernanceService {

    private final PartnerWebhookKeyRepository keyRepo;
    private final PartnerApiUsageDailyRepository usageRepo;

    @Builder
    public record QuotaStatus(
            String partnerId,
            String keyId,
            String environment,
            long dailyUsed,
            int dailyLimit,
            long dailyRemaining,
            long rejectedToday,
            String scopes
    ) {}

    /**
     * Authorizes a partner request by keyId against scope, community restriction, sandbox isolation,
     * and daily quota limits, incrementing daily usage atomically in {@code partner_api_usage_daily}.
     */
    @Transactional
    public QuotaStatus authorizeAndMeter(
            String partnerId,
            String keyId,
            String requiredScope,
            Long communityId,
            boolean sandboxRouteRequested) {
        PartnerWebhookKey key = resolveKey(partnerId, keyId);
        Instant now = Instant.now();

        if ("REVOKED".equalsIgnoreCase(key.getStatus())) {
            recordRejected(key.getPartnerId());
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Partner key is revoked");
        }
        if ("ROTATING_GRACE".equalsIgnoreCase(key.getStatus())
                && key.getGraceUntil() != null && now.isAfter(key.getGraceUntil())) {
            recordRejected(key.getPartnerId());
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Partner key grace period expired");
        }
        if (key.getExpiresAt() != null && now.isAfter(key.getExpiresAt())) {
            recordRejected(key.getPartnerId());
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Partner key expired");
        }

        // Sandbox isolation: SANDBOX keys cannot invoke LIVE production partner routes
        String env = key.getEnvironment() != null ? key.getEnvironment() : "LIVE";
        if ("SANDBOX".equalsIgnoreCase(env) && !sandboxRouteRequested) {
            recordRejected(key.getPartnerId());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "SANDBOX key cannot invoke LIVE production endpoints; pass X-Sandbox-Mode: true or use sandbox endpoints");
        }

        // Scope check
        if (requiredScope != null && !requiredScope.isBlank() && !hasScope(key.getScopes(), requiredScope)) {
            recordRejected(key.getPartnerId());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Missing required partner scope: " + requiredScope);
        }

        // Community isolation is fail-closed whenever the operation names a tenant.
        if (communityId != null) {
            if (key.getAllowedCommunityIds() == null || key.getAllowedCommunityIds().isBlank()) {
                recordRejected(key.getPartnerId());
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Partner key has no authorized community allowlist");
            }
            boolean allowed = Arrays.stream(key.getAllowedCommunityIds().split(","))
                    .map(String::trim)
                    .anyMatch(id -> id.equals(String.valueOf(communityId)));
            if (!allowed) {
                recordRejected(key.getPartnerId());
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Partner key not authorized for community " + communityId);
            }
        }

        // Daily persistent quota check
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        PartnerApiUsageDaily usage = usageRepo.findByPartnerIdAndUsageDate(key.getPartnerId(), today)
                .orElseGet(() -> PartnerApiUsageDaily.builder()
                        .partnerId(key.getPartnerId())
                        .usageDate(today)
                        .requestCount(0L)
                        .rejectedCount(0L)
                        .build());

        int limit = key.getDailyQuota() != null ? key.getDailyQuota() : 10000;
        if (usage.getRequestCount() >= limit) {
            usage.setRejectedCount(usage.getRejectedCount() + 1);
            usage.setLastRequestAt(now);
            usageRepo.save(usage);
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Daily API quota exhausted for partner " + key.getPartnerId() + " (" + limit + "/day)");
        }

        usage.setRequestCount(usage.getRequestCount() + 1);
        usage.setLastRequestAt(now);
        usageRepo.save(usage);

        return QuotaStatus.builder()
                .partnerId(key.getPartnerId())
                .keyId(key.getKeyId())
                .environment(env)
                .dailyUsed(usage.getRequestCount())
                .dailyLimit(limit)
                .dailyRemaining(Math.max(0L, limit - usage.getRequestCount()))
                .rejectedToday(usage.getRejectedCount())
                .scopes(key.getScopes())
                .build();
    }

    @Transactional(readOnly = true)
    public QuotaStatus getDailyQuotaStatus(String partnerId) {
        String normPartner = partnerId.trim().toUpperCase(Locale.ROOT);
        PartnerWebhookKey key = keyRepo.findFirstByPartnerIdAndStatusOrderByCreatedAtDesc(normPartner, "ACTIVE")
                .orElse(null);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        PartnerApiUsageDaily usage = usageRepo.findByPartnerIdAndUsageDate(normPartner, today).orElse(null);
        int limit = key != null && key.getDailyQuota() != null ? key.getDailyQuota() : 10000;
        long used = usage != null ? usage.getRequestCount() : 0L;
        return QuotaStatus.builder()
                .partnerId(normPartner)
                .keyId(key != null ? key.getKeyId() : null)
                .environment(key != null ? key.getEnvironment() : "SANDBOX")
                .dailyUsed(used)
                .dailyLimit(limit)
                .dailyRemaining(Math.max(0L, limit - used))
                .rejectedToday(usage != null ? usage.getRejectedCount() : 0L)
                .scopes(key != null ? key.getScopes() : "")
                .build();
    }

    /**
     * Generates signed headers & simulates canonical HMAC verification in sandbox mode without mutating live data.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> simulateSandboxWebhook(
            String partnerId,
            String keyId,
            String method,
            String path,
            String rawBody) {
        PartnerWebhookKey key = resolveKey(partnerId, keyId);
        Instant now = Instant.now();
        long ts = now.getEpochSecond();
        String nonce = "sbx-" + UUID.randomUUID().toString().substring(0, 12);
        String canonical = PartnerHmacKeyRotationService.buildCanonicalPayload(method, path, ts, nonce, rawBody);
        String sig = "sha256=" + PartnerHmacKeyRotationService.signCanonical(key.getSecretHex(), canonical);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sandbox", true);
        result.put("partnerId", key.getPartnerId());
        result.put("keyId", key.getKeyId());
        result.put("environment", key.getEnvironment());
        result.put("headers", Map.of(
                "X-Partner-ID", key.getPartnerId(),
                "X-Key-ID", key.getKeyId(),
                "X-Timestamp", String.valueOf(ts),
                "X-Nonce", nonce,
                "X-Signature", sig,
                "X-Sandbox-Mode", "true"
        ));
        result.put("canonicalString", canonical);
        result.put("note", "SAMPLE_SANDBOX_SIMULATION - signed with partner key without mutating live records");
        return result;
    }

    private PartnerWebhookKey resolveKey(String partnerId, String keyId) {
        if (keyId != null && !keyId.isBlank()) {
            return keyRepo.findByKeyId(keyId.trim())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unknown X-Key-ID"));
        }
        if (partnerId != null && !partnerId.isBlank()) {
            return keyRepo.findFirstByPartnerIdAndStatusOrderByCreatedAtDesc(
                            partnerId.trim().toUpperCase(Locale.ROOT), "ACTIVE")
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "No ACTIVE key for partner"));
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing X-Key-ID or X-Partner-ID");
    }

    private boolean hasScope(String scopesCsv, String requiredScope) {
        if (scopesCsv == null || scopesCsv.isBlank()) return false;
        return Arrays.stream(scopesCsv.split(","))
                .map(String::trim)
                .anyMatch(s -> "*".equals(s) || s.equalsIgnoreCase(requiredScope));
    }

    private void recordRejected(String partnerId) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        PartnerApiUsageDaily usage = usageRepo.findByPartnerIdAndUsageDate(partnerId, today)
                .orElseGet(() -> PartnerApiUsageDaily.builder()
                        .partnerId(partnerId)
                        .usageDate(today)
                        .requestCount(0L)
                        .rejectedCount(0L)
                        .build());
        usage.setRejectedCount(usage.getRejectedCount() + 1);
        usage.setLastRequestAt(Instant.now());
        usageRepo.save(usage);
    }
}
