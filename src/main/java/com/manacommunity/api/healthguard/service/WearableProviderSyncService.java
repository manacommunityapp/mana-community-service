package com.manacommunity.api.healthguard.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.healthguard.dto.*;
import com.manacommunity.api.healthguard.entity.HealthDataConsent;
import com.manacommunity.api.healthguard.entity.WearableProviderConnection;
import com.manacommunity.api.healthguard.provider.FitbitProviderAdapter;
import com.manacommunity.api.healthguard.provider.HealthProviderCatalog;
import com.manacommunity.api.healthguard.provider.HealthProviderProperties;
import com.manacommunity.api.healthguard.provider.WearableProviderAdapter;
import com.manacommunity.api.healthguard.repository.HealthDataConsentRepository;
import com.manacommunity.api.healthguard.repository.WearableProviderConnectionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class WearableProviderSyncService {

    private static final long STATE_TTL_SECONDS = 600L;

    private final Map<String, WearableProviderAdapter> adapters;
    private final WearableProviderConnectionRepository connectionRepository;
    private final HealthDataConsentRepository consentRepository;
    private final HealthDataService healthDataService;
    private final HealthProviderProperties properties;
    private final ObjectMapper objectMapper;
    private final byte[] fallbackStateKey;

    @Autowired
    public WearableProviderSyncService(
            List<WearableProviderAdapter> adapterList,
            WearableProviderConnectionRepository connectionRepository,
            HealthDataConsentRepository consentRepository,
            HealthDataService healthDataService,
            HealthProviderProperties properties,
            ObjectMapper objectMapper) {
        this.adapters = adapterList.stream()
                .collect(Collectors.toMap(WearableProviderAdapter::getProvider, Function.identity()));
        this.connectionRepository = connectionRepository;
        this.consentRepository = consentRepository;
        this.healthDataService = healthDataService;
        this.properties = properties;
        this.objectMapper = objectMapper;
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        this.fallbackStateKey = key;
    }

    public List<HealthProviderStatusDto> getProviderStatuses(Long userId) {
        Map<String, WearableProviderConnection> connByProvider = connectionRepository
                .findByUserIdOrderByProviderAsc(userId).stream()
                .collect(Collectors.toMap(WearableProviderConnection::getProvider, Function.identity(), (a, b) -> a));

        Map<String, List<String>> activeScopesByProvider = consentRepository
                .findByUserIdAndRevokedAtIsNullOrderByProviderAscDataScopeAsc(userId).stream()
                .collect(Collectors.groupingBy(
                        HealthDataConsent::getProvider,
                        Collectors.mapping(HealthDataConsent::getDataScope, Collectors.toList())
                ));

        OffsetDateTime staleCutoff = OffsetDateTime.now().minus(HealthProviderCatalog.STALE_THRESHOLD);

        return HealthProviderCatalog.PROVIDERS.stream().map(spec -> {
            WearableProviderAdapter adapter = adapters.get(spec.provider());
            boolean configured = adapter != null && adapter.isConfigured();
            WearableProviderConnection conn = connByProvider.get(spec.provider());
            List<String> grantedScopes = activeScopesByProvider.getOrDefault(spec.provider(), List.of());

            String status;
            if (!configured) {
                status = "UNCONFIGURED";
            } else if (conn != null) {
                status = conn.getStatus();
            } else if (!grantedScopes.isEmpty()
                    && HealthProviderCatalog.MODE_DEVICE_BRIDGE.equals(spec.connectionMode())) {
                status = "CONNECTED";
            } else {
                status = "DISCONNECTED";
            }

            OffsetDateTime lastSyncedAt = conn != null ? conn.getLastSyncedAt() : null;
            boolean connected = "CONNECTED".equals(status) || "SYNCING".equals(status) || "STALE".equals(status);
            boolean stale = connected && (lastSyncedAt == null || lastSyncedAt.isBefore(staleCutoff));
            if (stale && "CONNECTED".equals(status)) {
                status = "STALE";
            }

            String note = !configured ? spec.unconfiguredNote()
                    : (HealthProviderCatalog.MODE_DEVICE_BRIDGE.equals(spec.connectionMode())
                    ? spec.unconfiguredNote()
                    : null);

            return HealthProviderStatusDto.builder()
                    .provider(spec.provider())
                    .displayName(spec.displayName())
                    .connectionMode(spec.connectionMode())
                    .configured(configured)
                    .status(status)
                    .externalUserId(conn != null ? conn.getExternalUserId() : null)
                    .grantedScopes(grantedScopes)
                    .supportedScopes(spec.supportedScopes())
                    .lastSyncedAt(lastSyncedAt)
                    .lastSyncStatus(conn != null ? conn.getLastSyncStatus() : null)
                    .lastSyncError(conn != null ? conn.getLastSyncError() : null)
                    .stale(stale)
                    .recordsSyncedTotal(conn != null && conn.getRecordsSyncedTotal() != null ? conn.getRecordsSyncedTotal() : 0L)
                    .note(note)
                    .build();
        }).toList();
    }

    public ProviderConnectUrlResponse createAuthorizationUrl(Long userId, String providerName, String redirectUri) {
        String provider = HealthProviderCatalog.normalizeProvider(providerName);
        WearableProviderAdapter adapter = requireCloudAdapter(provider);
        validateRedirectUri(redirectUri);

        if (!adapter.isConfigured()) {
            HealthProviderCatalog.ProviderSpec spec = HealthProviderCatalog.getSpec(provider);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, spec.unconfiguredNote());
        }

        String state = signState(userId, provider);
        String authorizationUrl = adapter.buildAuthorizationUrl(userId, state, redirectUri.trim());
        return ProviderConnectUrlResponse.builder()
                .provider(provider)
                .authorizationUrl(authorizationUrl)
                .state(state)
                .build();
    }

    @Transactional
    public HealthProviderStatusDto completeOAuthCallback(
            Long userId, String providerName, String code, String state, String redirectUri) {
        String provider = HealthProviderCatalog.normalizeProvider(providerName);
        WearableProviderAdapter adapter = requireCloudAdapter(provider);
        validateRedirectUri(redirectUri);

        if (!adapter.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    HealthProviderCatalog.getSpec(provider).unconfiguredNote());
        }
        verifyState(state, userId, provider);

        WearableProviderAdapter.ProviderTokenResult tokens = adapter.exchangeCode(code, redirectUri.trim());
        HealthProviderCatalog.ProviderSpec spec = HealthProviderCatalog.getSpec(provider);

        WearableProviderConnection conn = connectionRepository.findByUserIdAndProvider(userId, provider)
                .orElseGet(() -> WearableProviderConnection.builder()
                        .userId(userId)
                        .provider(provider)
                        .connectionMode(spec.connectionMode())
                        .build());
        conn.setAccessToken(tokens.accessToken());
        if (StringUtils.hasText(tokens.refreshToken())) {
            conn.setRefreshToken(tokens.refreshToken());
        }
        conn.setTokenExpiresAt(tokens.expiresAt());
        conn.setExternalUserId(tokens.externalUserId());
        conn.setStatus("CONNECTED");
        conn.setLastSyncError(null);
        List<String> grantedScopes = (tokens.grantedScopes() == null || tokens.grantedScopes().isEmpty())
                ? List.of("STEPS") : tokens.grantedScopes();
        conn.setGrantedScopes(String.join(",", grantedScopes));
        connectionRepository.save(conn);

        HealthDataConsentRequest consentReq = new HealthDataConsentRequest();
        consentReq.setProvider(provider);
        consentReq.setConsentVersion("oauth-v1");
        consentReq.setGrantedScopes(grantedScopes);
        healthDataService.saveConsents(userId, consentReq);

        // Initial 7-day backfill is best-effort so OAuth connection still succeeds if vendor rate-limits.
        try {
            syncProvider(userId, provider);
        } catch (Exception ex) {
            log.warn("Initial sync after OAuth failed for user {} provider {}: {}", userId, provider, ex.getMessage());
        }

        return getProviderStatuses(userId).stream()
                .filter(s -> s.provider().equals(provider))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public ProviderSyncResponse syncProvider(Long userId, String providerName) {
        String provider = HealthProviderCatalog.normalizeProvider(providerName);
        WearableProviderAdapter adapter = adapters.get(provider);
        if (adapter == null) {
            throw new IllegalArgumentException("No adapter registered for " + provider);
        }

        WearableProviderConnection conn = connectionRepository.findByUserIdAndProvider(userId, provider)
                .orElse(null);

        if (HealthProviderCatalog.MODE_DEVICE_BRIDGE.equals(adapter.getConnectionMode())) {
            OffsetDateTime last = conn != null ? conn.getLastSyncedAt() : null;
            return ProviderSyncResponse.builder()
                    .provider(provider)
                    .status(conn != null ? conn.getStatus() : "DISCONNECTED")
                    .recordsIngested(0)
                    .syncedAt(last)
                    .error(null)
                    .build();
        }

        if (!adapter.isConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    HealthProviderCatalog.getSpec(provider).unconfiguredNote());
        }
        if (conn == null || !StringUtils.hasText(conn.getAccessToken())) {
            throw new IllegalStateException(provider + " is not connected for this user");
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        conn.setLastSyncStartedAt(now);
        conn.setLastSyncStatus("RUNNING");

        try {
            if (conn.getTokenExpiresAt() != null
                    && conn.getTokenExpiresAt().isBefore(now.plusSeconds(60))
                    && StringUtils.hasText(conn.getRefreshToken())) {
                WearableProviderAdapter.ProviderTokenResult refreshed = adapter.refreshToken(conn.getRefreshToken());
                conn.setAccessToken(refreshed.accessToken());
                if (StringUtils.hasText(refreshed.refreshToken())) {
                    conn.setRefreshToken(refreshed.refreshToken());
                }
                conn.setTokenExpiresAt(refreshed.expiresAt());
            }

            OffsetDateTime from = conn.getLastSyncedAt() != null
                    ? conn.getLastSyncedAt().minusHours(2)
                    : now.minusDays(7);
            WearableProviderAdapter.ProviderSyncResult syncResult = adapter.syncLatest(conn, from, now);

            int ingested = 0;
            if (syncResult.observations() != null && !syncResult.observations().isEmpty()) {
                List<HealthObservationBatchRequest.Observation> consentedObs = filterConsentedObservations(
                        userId, provider, syncResult.observations());
                if (!consentedObs.isEmpty()) {
                    HealthObservationBatchRequest batch = new HealthObservationBatchRequest();
                    batch.setProvider(provider);
                    batch.setObservations(consentedObs);
                    ingested = healthDataService.saveObservations(userId, batch);
                }
            }

            conn.setStatus("CONNECTED");
            conn.setLastSyncedAt(now);
            conn.setLastSyncStatus("SUCCEEDED");
            conn.setLastSyncError(null);
            if (syncResult.nextCursor() != null) {
                conn.setSyncCursor(syncResult.nextCursor());
            }
            connectionRepository.save(conn);

            return ProviderSyncResponse.builder()
                    .provider(provider)
                    .status("SUCCEEDED")
                    .recordsIngested(ingested)
                    .syncedAt(now)
                    .error(null)
                    .build();
        } catch (Exception ex) {
            String msg = ex.getMessage() != null ? ex.getMessage() : "Sync failed";
            if (msg.length() > 480) msg = msg.substring(0, 480);
            conn.setStatus("ERROR");
            conn.setLastSyncStatus("FAILED");
            conn.setLastSyncError(msg);
            connectionRepository.save(conn);
            return ProviderSyncResponse.builder()
                    .provider(provider)
                    .status("FAILED")
                    .recordsIngested(0)
                    .syncedAt(now)
                    .error(msg)
                    .build();
        }
    }

    @Transactional
    public void disconnectProvider(Long userId, String providerName) {
        String provider = HealthProviderCatalog.normalizeProvider(providerName);
        connectionRepository.findByUserIdAndProvider(userId, provider).ifPresent(conn -> {
            conn.setAccessToken(null);
            conn.setRefreshToken(null);
            conn.setTokenExpiresAt(null);
            conn.setExternalUserId(null);
            conn.setGrantedScopes(null);
            conn.setStatus("DISCONNECTED");
            conn.setLastSyncError(null);
            connectionRepository.save(conn);
        });
        OffsetDateTime now = OffsetDateTime.now();
        consentRepository.findByUserIdAndProviderAndRevokedAtIsNull(userId, provider)
                .forEach(c -> c.setRevokedAt(now));
    }

    public boolean verifyFitbitChallenge(String verifyCode) {
        WearableProviderAdapter adapter = adapters.get(HealthProviderCatalog.FITBIT);
        if (adapter instanceof FitbitProviderAdapter fitbit) {
            return fitbit.verifyWebhookVerificationCode(verifyCode);
        }
        return false;
    }

    @Transactional
    public int handleFitbitWebhook(String signatureHeader, String rawBody) {
        WearableProviderAdapter adapter = adapters.get(HealthProviderCatalog.FITBIT);
        if (!(adapter instanceof FitbitProviderAdapter fitbit) || !fitbit.verifyWebhookSignature(rawBody, signatureHeader)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Fitbit webhook signature");
        }
        if (!StringUtils.hasText(rawBody)) return 0;

        Set<String> ownerIds = new LinkedHashSet<>();
        try {
            JsonNode root = objectMapper.readTree(rawBody);
            if (root.isArray()) {
                for (JsonNode event : root) {
                    String ownerId = event.path("ownerId").asText(null);
                    if (StringUtils.hasText(ownerId)) {
                        ownerIds.add(ownerId);
                    }
                }
            }
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed Fitbit webhook payload");
        }

        int syncedUsers = 0;
        for (String ownerId : ownerIds) {
            for (WearableProviderConnection conn :
                    connectionRepository.findByProviderAndExternalUserId(HealthProviderCatalog.FITBIT, ownerId)) {
                syncProvider(conn.getUserId(), HealthProviderCatalog.FITBIT);
                syncedUsers++;
            }
        }
        return syncedUsers;
    }

    private List<HealthObservationBatchRequest.Observation> filterConsentedObservations(
            Long userId, String provider, List<HealthObservationBatchRequest.Observation> raw) {
        Set<String> activeScopes = consentRepository.findByUserIdAndProviderAndRevokedAtIsNull(userId, provider)
                .stream().map(HealthDataConsent::getDataScope).collect(Collectors.toSet());
        return raw.stream().filter(obs -> {
            String type = HealthProviderCatalog.normalizeObservationType(obs.getType());
            String scope = HealthProviderCatalog.scopeForObservationType(type);
            return activeScopes.contains(scope);
        }).toList();
    }

    private WearableProviderAdapter requireCloudAdapter(String provider) {
        WearableProviderAdapter adapter = adapters.get(provider);
        if (adapter == null || !HealthProviderCatalog.MODE_CLOUD_OAUTH.equals(adapter.getConnectionMode())) {
            throw new IllegalArgumentException(provider + " does not use server OAuth");
        }
        return adapter;
    }

    private void validateRedirectUri(String redirectUri) {
        if (!StringUtils.hasText(redirectUri)) {
            throw new IllegalArgumentException("redirectUri is required");
        }
        try {
            URI uri = URI.create(redirectUri.trim());
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
            String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
            boolean valid = "https".equals(scheme)
                    || ("http".equals(scheme) && ("localhost".equals(host) || "127.0.0.1".equals(host)))
                    || "mana".equals(scheme)
                    || "mana-community".equals(scheme);
            if (!valid) {
                throw new IllegalArgumentException("Unsupported OAuth redirectUri scheme");
            }
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid redirectUri");
        }
    }

    private String signState(Long userId, String provider) {
        long issuedAt = Instant.now().getEpochSecond();
        String payload = userId + ":" + provider + ":" + issuedAt;
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String sig = hmacSha256Base64Url(encodedPayload);
        return encodedPayload + "." + sig;
    }

    private void verifyState(String state, Long expectedUserId, String expectedProvider) {
        if (!StringUtils.hasText(state) || !state.contains(".")) {
            throw new IllegalArgumentException("Invalid OAuth state");
        }
        String[] parts = state.split("\\.", 2);
        String expectedSig = hmacSha256Base64Url(parts[0]);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("OAuth state signature mismatch");
        }
        String decoded = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        String[] fields = decoded.split(":", 3);
        if (fields.length != 3) {
            throw new IllegalArgumentException("Malformed OAuth state payload");
        }
        long userId = Long.parseLong(fields[0]);
        String provider = fields[1];
        long issuedAt = Long.parseLong(fields[2]);
        if (!expectedUserId.equals(userId) || !expectedProvider.equals(provider)) {
            throw new IllegalArgumentException("OAuth state does not match current user or provider");
        }
        if (Instant.now().getEpochSecond() - issuedAt > STATE_TTL_SECONDS) {
            throw new IllegalArgumentException("OAuth state has expired");
        }
    }

    private String hmacSha256Base64Url(String data) {
        try {
            byte[] keyBytes = StringUtils.hasText(properties.getOauthStateSecret())
                    ? properties.getOauthStateSecret().getBytes(StandardCharsets.UTF_8)
                    : fallbackStateKey;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Could not compute OAuth state signature", ex);
        }
    }
}
