package com.manacommunity.api.healthguard.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.healthguard.dto.HealthObservationBatchRequest;
import com.manacommunity.api.healthguard.entity.WearableProviderConnection;
import lombok.extern.slf4j.Slf4j;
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

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Component
public class FitbitProviderAdapter implements WearableProviderAdapter {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;

    private final HealthProviderProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    @Autowired
    public FitbitProviderAdapter(HealthProviderProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, defaultRestClient());
    }

    public FitbitProviderAdapter(HealthProviderProperties properties, ObjectMapper objectMapper, RestClient restClient) {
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
        return HealthProviderCatalog.FITBIT;
    }

    @Override
    public String getConnectionMode() {
        return HealthProviderCatalog.MODE_CLOUD_OAUTH;
    }

    @Override
    public boolean isConfigured() {
        HealthProviderProperties.Fitbit cfg = properties.getFitbit();
        return StringUtils.hasText(cfg.getClientId()) && StringUtils.hasText(cfg.getClientSecret());
    }

    @Override
    public String buildAuthorizationUrl(Long userId, String state, String redirectUri) {
        requireConfigured();
        HealthProviderProperties.Fitbit cfg = properties.getFitbit();
        return UriComponentsBuilder.fromUriString(cfg.getAuthUrl())
                .queryParam("response_type", "code")
                .queryParam("client_id", cfg.getClientId())
                .queryParam("redirect_uri", redirectUri)
                .queryParam("scope", cfg.getScopes())
                .queryParam("state", state)
                .build()
                .encode()
                .toUriString();
    }

    @Override
    public ProviderTokenResult exchangeCode(String code, String redirectUri) {
        requireConfigured();
        HealthProviderProperties.Fitbit cfg = properties.getFitbit();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", redirectUri);
        form.add("client_id", cfg.getClientId());
        return postTokenForm(cfg, form);
    }

    @Override
    public ProviderTokenResult refreshToken(String refreshToken) {
        requireConfigured();
        HealthProviderProperties.Fitbit cfg = properties.getFitbit();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        return postTokenForm(cfg, form);
    }

    private ProviderTokenResult postTokenForm(HealthProviderProperties.Fitbit cfg, MultiValueMap<String, String> form) {
        String basicAuth = Base64.getEncoder().encodeToString(
                (cfg.getClientId() + ":" + cfg.getClientSecret()).getBytes(StandardCharsets.UTF_8));
        String body = restClient.post()
                .uri(cfg.getTokenUrl())
                .header(HttpHeaders.AUTHORIZATION, "Basic " + basicAuth)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class);

        try {
            JsonNode json = objectMapper.readTree(body);
            String accessToken = json.path("access_token").asText(null);
            String refreshToken = json.path("refresh_token").asText(null);
            long expiresIn = json.path("expires_in").asLong(28_800L);
            String externalUserId = json.path("user_id").asText(null);
            String scopeStr = json.path("scope").asText("");
            List<String> grantedScopes = mapFitbitScopes(scopeStr);
            if (!StringUtils.hasText(accessToken)) {
                throw new IllegalStateException("Fitbit token response did not contain an access_token");
            }
            return new ProviderTokenResult(
                    accessToken,
                    refreshToken,
                    OffsetDateTime.now(ZoneOffset.UTC).plusSeconds(expiresIn),
                    externalUserId,
                    grantedScopes
            );
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse Fitbit token response", ex);
        }
    }

    @Override
    public ProviderSyncResult syncLatest(WearableProviderConnection connection, OffsetDateTime from, OffsetDateTime to) {
        requireConfigured();
        String token = connection.getAccessToken();
        if (!StringUtils.hasText(token)) {
            throw new IllegalStateException("Fitbit access token is missing for user " + connection.getUserId());
        }

        LocalDate startDate = from.atZoneSameInstant(ZoneOffset.UTC).toLocalDate();
        LocalDate endDate = to.atZoneSameInstant(ZoneOffset.UTC).toLocalDate();
        String base = properties.getFitbit().getApiBaseUrl();

        List<HealthObservationBatchRequest.Observation> observations = new ArrayList<>();
        fetchSteps(base, token, startDate, endDate, observations);
        fetchHeartRate(base, token, startDate, endDate, observations);
        fetchSpo2(base, token, startDate, endDate, observations);

        return new ProviderSyncResult(observations, null, endDate.format(DATE_FMT));
    }

    private void fetchSteps(String base, String token, LocalDate start, LocalDate end,
                            List<HealthObservationBatchRequest.Observation> out) {
        String url = String.format("%s/1/user/-/activities/steps/date/%s/%s.json",
                base, start.format(DATE_FMT), end.format(DATE_FMT));
        JsonNode root = getJson(url, token);
        if (root == null) return;
        for (JsonNode entry : root.path("activities-steps")) {
            String dateStr = entry.path("dateTime").asText("");
            String valueStr = entry.path("value").asText("");
            if (!StringUtils.hasText(dateStr) || !StringUtils.hasText(valueStr)) continue;
            try {
                BigDecimal steps = new BigDecimal(valueStr);
                LocalDate day = LocalDate.parse(dateStr, DATE_FMT);
                OffsetDateTime dayStart = day.atStartOfDay().atOffset(ZoneOffset.UTC);
                out.add(buildObservation("fitbit:steps:" + dateStr, "STEPS", steps, "count",
                        dayStart, dayStart.plusDays(1).minusSeconds(1)));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private void fetchHeartRate(String base, String token, LocalDate start, LocalDate end,
                                List<HealthObservationBatchRequest.Observation> out) {
        String url = String.format("%s/1/user/-/activities/heart/date/%s/%s.json",
                base, start.format(DATE_FMT), end.format(DATE_FMT));
        JsonNode root = getJson(url, token);
        if (root == null) return;
        for (JsonNode entry : root.path("activities-heart")) {
            String dateStr = entry.path("dateTime").asText("");
            JsonNode restingHr = entry.path("value").path("restingHeartRate");
            if (!StringUtils.hasText(dateStr) || restingHr.isMissingNode() || !restingHr.isNumber()) continue;
            LocalDate day = LocalDate.parse(dateStr, DATE_FMT);
            OffsetDateTime dayStart = day.atStartOfDay().atOffset(ZoneOffset.UTC);
            out.add(buildObservation("fitbit:hr:" + dateStr, "HEART_RATE",
                    BigDecimal.valueOf(restingHr.asDouble()), "bpm",
                    dayStart, dayStart.plusDays(1).minusSeconds(1)));
        }
    }

    private void fetchSpo2(String base, String token, LocalDate start, LocalDate end,
                           List<HealthObservationBatchRequest.Observation> out) {
        String url = String.format("%s/1/user/-/spo2/date/%s/%s.json",
                base, start.format(DATE_FMT), end.format(DATE_FMT));
        try {
            JsonNode root = getJson(url, token);
            if (root == null || !root.isArray()) return;
            for (JsonNode entry : root) {
                String dateStr = entry.path("dateTime").asText("");
                JsonNode avg = entry.path("value").path("avg");
                if (!StringUtils.hasText(dateStr) || avg.isMissingNode() || !avg.isNumber()) continue;
                LocalDate day = LocalDate.parse(dateStr, DATE_FMT);
                OffsetDateTime dayStart = day.atStartOfDay().atOffset(ZoneOffset.UTC);
                out.add(buildObservation("fitbit:spo2:" + dateStr, "SPO2",
                        BigDecimal.valueOf(avg.asDouble()), "%",
                        dayStart, dayStart.plusDays(1).minusSeconds(1)));
            }
        } catch (Exception ex) {
            // SpO2 scope or hardware may not be enabled on all Fitbit devices; keep steps/HR sync alive
            log.debug("Fitbit SpO2 fetch skipped: {}", ex.getMessage());
        }
    }

    private JsonNode getJson(String url, String token) {
        String body = restClient.get()
                .uri(url)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .retrieve()
                .body(String.class);
        if (!StringUtils.hasText(body)) return null;
        try {
            return objectMapper.readTree(body);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid JSON returned by Fitbit API", ex);
        }
    }

    public boolean verifyWebhookVerificationCode(String verifyCode) {
        String secret = properties.getFitbit().getWebhookVerificationSecret();
        if (!StringUtils.hasText(secret) || !StringUtils.hasText(verifyCode)) {
            return false;
        }
        return MessageDigest.isEqual(
                secret.getBytes(StandardCharsets.UTF_8),
                verifyCode.getBytes(StandardCharsets.UTF_8));
    }

    public boolean verifyWebhookSignature(String rawBody, String signatureHeader) {
        String clientSecret = properties.getFitbit().getClientSecret();
        if (!StringUtils.hasText(clientSecret) || !StringUtils.hasText(signatureHeader) || rawBody == null) {
            return false;
        }
        try {
            String key = clientSecret + "&";
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            byte[] digest = mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8));
            String expected = Base64.getEncoder().encodeToString(digest);
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    signatureHeader.trim().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            return false;
        }
    }

    private List<String> mapFitbitScopes(String rawScope) {
        Set<String> mapped = new LinkedHashSet<>();
        String lower = rawScope == null ? "" : rawScope.toLowerCase(Locale.ROOT);
        if (lower.contains("activity")) mapped.add("STEPS");
        if (lower.contains("heartrate")) mapped.add("HEART_RATE");
        if (lower.contains("oxygen_saturation")) mapped.add("SPO2");
        if (lower.contains("sleep")) mapped.add("SLEEP");
        if (mapped.isEmpty()) mapped.add("STEPS");
        return List.copyOf(mapped);
    }

    private HealthObservationBatchRequest.Observation buildObservation(
            String recordId, String type, BigDecimal value, String unit,
            OffsetDateTime start, OffsetDateTime end) {
        HealthObservationBatchRequest.Observation obs = new HealthObservationBatchRequest.Observation();
        obs.setSourceRecordId(recordId);
        obs.setSourceApp("Fitbit Web API");
        obs.setType(type);
        obs.setNumericValue(value);
        obs.setUnit(unit);
        obs.setStartedAt(start);
        obs.setEndedAt(end);
        return obs;
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new IllegalStateException("Fitbit OAuth client credentials are not configured on this server.");
        }
    }
}
