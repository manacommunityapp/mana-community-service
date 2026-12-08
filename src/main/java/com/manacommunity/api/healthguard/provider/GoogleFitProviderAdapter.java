package com.manacommunity.api.healthguard.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.healthguard.dto.HealthObservationBatchRequest;
import com.manacommunity.api.healthguard.entity.WearableProviderConnection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Component
public class GoogleFitProviderAdapter implements WearableProviderAdapter {

    private final HealthProviderProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    @Autowired
    public GoogleFitProviderAdapter(HealthProviderProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, defaultRestClient());
    }

    public GoogleFitProviderAdapter(HealthProviderProperties properties, ObjectMapper objectMapper, RestClient restClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.restClient = restClient;
    }

    private static RestClient defaultRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(20_000);
        return RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public String getProvider() {
        return HealthProviderCatalog.GOOGLE_FIT;
    }

    @Override
    public String getConnectionMode() {
        return HealthProviderCatalog.MODE_CLOUD_OAUTH;
    }

    @Override
    public boolean isConfigured() {
        HealthProviderProperties.GoogleFit cfg = properties.getGoogleFit();
        return StringUtils.hasText(cfg.getClientId()) && StringUtils.hasText(cfg.getClientSecret());
    }

    @Override
    public String buildAuthorizationUrl(Long userId, String state, String redirectUri) {
        requireConfigured();
        HealthProviderProperties.GoogleFit cfg = properties.getGoogleFit();
        return UriComponentsBuilder.fromUriString(cfg.getAuthUrl())
                .queryParam("response_type", "code")
                .queryParam("client_id", cfg.getClientId())
                .queryParam("redirect_uri", redirectUri)
                .queryParam("scope", cfg.getScopes())
                .queryParam("access_type", "offline")
                .queryParam("prompt", "consent")
                .queryParam("state", state)
                .build()
                .encode()
                .toUriString();
    }

    @Override
    public ProviderTokenResult exchangeCode(String code, String redirectUri) {
        requireConfigured();
        HealthProviderProperties.GoogleFit cfg = properties.getGoogleFit();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", redirectUri);
        form.add("client_id", cfg.getClientId());
        form.add("client_secret", cfg.getClientSecret());
        return postTokenForm(cfg, form);
    }

    @Override
    public ProviderTokenResult refreshToken(String refreshToken) {
        requireConfigured();
        HealthProviderProperties.GoogleFit cfg = properties.getGoogleFit();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        form.add("client_id", cfg.getClientId());
        form.add("client_secret", cfg.getClientSecret());
        return postTokenForm(cfg, form);
    }

    private ProviderTokenResult postTokenForm(HealthProviderProperties.GoogleFit cfg, MultiValueMap<String, String> form) {
        String body = restClient.post()
                .uri(cfg.getTokenUrl())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class);

        try {
            JsonNode json = objectMapper.readTree(body);
            String accessToken = json.path("access_token").asText(null);
            String refreshToken = json.path("refresh_token").asText(null);
            long expiresIn = json.path("expires_in").asLong(3600L);
            String scopeStr = json.path("scope").asText("");
            if (!StringUtils.hasText(accessToken)) {
                throw new IllegalStateException("Google Fit token response did not contain an access_token");
            }
            return new ProviderTokenResult(
                    accessToken,
                    refreshToken,
                    OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(expiresIn),
                    null,
                    mapGoogleScopes(scopeStr)
            );
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse Google Fit token response", ex);
        }
    }

    @Override
    public ProviderSyncResult syncLatest(WearableProviderConnection connection, OffsetDateTime from, OffsetDateTime to) {
        requireConfigured();
        String token = connection.getAccessToken();
        if (!StringUtils.hasText(token)) {
            throw new IllegalStateException("Google Fit access token is missing for user " + connection.getUserId());
        }

        String url = properties.getGoogleFit().getApiBaseUrl() + "/users/me/dataset:aggregate";
        Map<String, Object> requestBody = Map.of(
                "aggregateBy", List.of(
                        Map.of("dataTypeName", "com.google.step_count.delta"),
                        Map.of("dataTypeName", "com.google.heart_rate.bpm")
                ),
                "bucketByTime", Map.of("durationMillis", 86_400_000L),
                "startTimeMillis", from.toInstant().toEpochMilli(),
                "endTimeMillis", to.toInstant().toEpochMilli()
        );

        String responseBody = restClient.post()
                .uri(url)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(requestBody)
                .retrieve()
                .body(String.class);

        List<HealthObservationBatchRequest.Observation> observations = parseAggregateResponse(responseBody);
        return new ProviderSyncResult(observations, null, to.toString());
    }

    private List<HealthObservationBatchRequest.Observation> parseAggregateResponse(String body) {
        List<HealthObservationBatchRequest.Observation> out = new ArrayList<>();
        if (!StringUtils.hasText(body)) return out;
        try {
            JsonNode root = objectMapper.readTree(body);
            for (JsonNode bucket : root.path("bucket")) {
                long startMs = bucket.path("startTimeMillis").asLong(0L);
                long endMs = bucket.path("endTimeMillis").asLong(0L);
                if (startMs <= 0 || endMs <= startMs) continue;
                OffsetDateTime start = OffsetDateTime.ofInstant(Instant.ofEpochMilli(startMs), ZoneOffset.UTC);
                OffsetDateTime end = OffsetDateTime.ofInstant(Instant.ofEpochMilli(endMs), ZoneOffset.UTC);

                for (JsonNode dataset : bucket.path("dataset")) {
                    for (JsonNode point : dataset.path("point")) {
                        String dataType = point.path("dataTypeName").asText("");
                        JsonNode values = point.path("value");
                        if (!values.isArray() || values.isEmpty()) continue;

                        if ("com.google.step_count.delta".equals(dataType)) {
                            long steps = values.get(0).path("intVal").asLong(0L);
                            if (steps > 0) {
                                out.add(buildObservation("gfit:steps:" + startMs, "STEPS",
                                        BigDecimal.valueOf(steps), "count", start, end));
                            }
                        } else if ("com.google.heart_rate.bpm".equals(dataType)
                                || "com.google.heart_rate.summary".equals(dataType)) {
                            double bpm = values.get(0).path("fpVal").asDouble(0.0);
                            if (bpm > 0) {
                                out.add(buildObservation("gfit:hr:" + startMs, "HEART_RATE",
                                        BigDecimal.valueOf(bpm), "bpm", start, end));
                            }
                        }
                    }
                }
            }
            return out;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse Google Fit aggregate response", ex);
        }
    }

    private List<String> mapGoogleScopes(String rawScope) {
        Set<String> mapped = new LinkedHashSet<>();
        String lower = rawScope == null ? "" : rawScope.toLowerCase(Locale.ROOT);
        if (lower.contains("activity")) mapped.add("STEPS");
        if (lower.contains("heart_rate")) mapped.add("HEART_RATE");
        if (lower.contains("sleep")) mapped.add("SLEEP");
        if (mapped.isEmpty()) mapped.add("STEPS");
        return List.copyOf(mapped);
    }

    private HealthObservationBatchRequest.Observation buildObservation(
            String recordId, String type, BigDecimal value, String unit,
            OffsetDateTime start, OffsetDateTime end) {
        HealthObservationBatchRequest.Observation obs = new HealthObservationBatchRequest.Observation();
        obs.setSourceRecordId(recordId);
        obs.setSourceApp("Google Fit REST API");
        obs.setType(type);
        obs.setNumericValue(value);
        obs.setUnit(unit);
        obs.setStartedAt(start);
        obs.setEndedAt(end);
        return obs;
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new IllegalStateException("Google Fit OAuth client credentials are not configured on this server.");
        }
    }
}
