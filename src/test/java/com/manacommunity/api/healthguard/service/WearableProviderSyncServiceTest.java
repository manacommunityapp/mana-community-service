package com.manacommunity.api.healthguard.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.healthguard.dto.HealthProviderStatusDto;
import com.manacommunity.api.healthguard.dto.ProviderConnectUrlResponse;
import com.manacommunity.api.healthguard.dto.ProviderSyncResponse;
import com.manacommunity.api.healthguard.entity.HealthDataConsent;
import com.manacommunity.api.healthguard.entity.WearableProviderConnection;
import com.manacommunity.api.healthguard.provider.DeviceBridgeProviderConfig.DeviceBridgeProviderAdapter;
import com.manacommunity.api.healthguard.provider.FitbitProviderAdapter;
import com.manacommunity.api.healthguard.provider.GoogleFitProviderAdapter;
import com.manacommunity.api.healthguard.provider.HealthProviderCatalog;
import com.manacommunity.api.healthguard.provider.HealthProviderProperties;
import com.manacommunity.api.healthguard.repository.HealthDataConsentRepository;
import com.manacommunity.api.healthguard.repository.WearableProviderConnectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
class WearableProviderSyncServiceTest {

    @Mock private WearableProviderConnectionRepository connectionRepository;
    @Mock private HealthDataConsentRepository consentRepository;
    @Mock private HealthDataService healthDataService;

    private HealthProviderProperties properties;
    private ObjectMapper objectMapper;
    private RestClient.Builder fitbitBuilder;
    private MockRestServiceServer fitbitServer;
    private RestClient.Builder gfitBuilder;
    private MockRestServiceServer gfitServer;
    private WearableProviderSyncService syncService;

    @BeforeEach
    void setUp() {
        properties = new HealthProviderProperties();
        properties.setOauthStateSecret("unit-test-hmac-secret-32-bytes!!");
        objectMapper = new ObjectMapper();

        fitbitBuilder = RestClient.builder();
        fitbitServer = MockRestServiceServer.bindTo(fitbitBuilder).build();

        gfitBuilder = RestClient.builder();
        gfitServer = MockRestServiceServer.bindTo(gfitBuilder).build();

        syncService = buildService();
    }

    private WearableProviderSyncService buildService() {
        return new WearableProviderSyncService(
                List.of(
                        new FitbitProviderAdapter(properties, objectMapper, fitbitBuilder.build()),
                        new GoogleFitProviderAdapter(properties, objectMapper, gfitBuilder.build()),
                        new DeviceBridgeProviderAdapter(HealthProviderCatalog.APPLE_HEALTH),
                        new DeviceBridgeProviderAdapter(HealthProviderCatalog.HEALTH_CONNECT),
                        new DeviceBridgeProviderAdapter(HealthProviderCatalog.SAMSUNG_HEALTH)
                ),
                connectionRepository,
                consentRepository,
                healthDataService,
                properties,
                objectMapper
        );
    }

    @Test
    @DisplayName("Reports UNCONFIGURED for cloud OAuth providers when credentials are empty")
    void reportsUnconfiguredCloudProvidersHonestly() {
        when(connectionRepository.findByUserIdOrderByProviderAsc(10L)).thenReturn(List.of());
        when(consentRepository.findByUserIdAndRevokedAtIsNullOrderByProviderAscDataScopeAsc(10L)).thenReturn(List.of());

        List<HealthProviderStatusDto> statuses = syncService.getProviderStatuses(10L);

        assertThat(statuses).hasSize(5);
        HealthProviderStatusDto fitbit = statuses.stream().filter(s -> s.provider().equals("FITBIT")).findFirst().orElseThrow();
        assertThat(fitbit.configured()).isFalse();
        assertThat(fitbit.status()).isEqualTo("UNCONFIGURED");

        assertThatThrownBy(() -> syncService.createAuthorizationUrl(10L, "FITBIT", "https://app.manacommunity.com/cb"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("Builds signed OAuth URL, exchanges Fitbit token, syncs steps/HR/SpO2, and verifies webhook HMAC")
    void fitbitOAuthCallbackAndSyncFlow() throws Exception {
        properties.getFitbit().setClientId("fb-client-1");
        properties.getFitbit().setClientSecret("fb-secret-1");
        properties.getFitbit().setWebhookVerificationSecret("verify-123");

        ProviderConnectUrlResponse connect = syncService.createAuthorizationUrl(
                10L, "FITBIT", "https://app.manacommunity.com/healthguard/connected-health");
        assertThat(connect.authorizationUrl()).contains("client_id=fb-client-1");
        assertThat(connect.state()).contains(".");

        fitbitServer.expect(requestTo("https://api.fitbit.com/oauth2/token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {
                          "access_token": "fb-acc-1",
                          "refresh_token": "fb-ref-1",
                          "expires_in": 28800,
                          "user_id": "FBUSER99",
                          "scope": "activity heartrate oxygen_saturation"
                        }
                        """, MediaType.APPLICATION_JSON));

        fitbitServer.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                org.hamcrest.Matchers.containsString("/1/user/-/activities/steps/date/")))
                .andRespond(withSuccess("""
                        {"activities-steps":[{"dateTime":"2026-12-08","value":"7450"}]}
                        """, MediaType.APPLICATION_JSON));
        fitbitServer.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                org.hamcrest.Matchers.containsString("/1/user/-/activities/heart/date/")))
                .andRespond(withSuccess("""
                        {"activities-heart":[{"dateTime":"2026-12-08","value":{"restingHeartRate":68}}]}
                        """, MediaType.APPLICATION_JSON));
        fitbitServer.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                org.hamcrest.Matchers.containsString("/1/user/-/spo2/date/")))
                .andRespond(withSuccess("""
                        [{"dateTime":"2026-12-08","value":{"avg":98.2}}]
                        """, MediaType.APPLICATION_JSON));

        WearableProviderConnection savedConn = WearableProviderConnection.builder()
                .userId(10L).provider("FITBIT").connectionMode("CLOUD_OAUTH")
                .status("CONNECTED").accessToken("fb-acc-1").refreshToken("fb-ref-1")
                .tokenExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(5))
                .externalUserId("FBUSER99").build();

        when(connectionRepository.findByUserIdAndProvider(10L, "FITBIT"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(savedConn));
        when(consentRepository.findByUserIdAndProviderAndRevokedAtIsNull(10L, "FITBIT"))
                .thenReturn(List.of(
                        HealthDataConsent.builder().provider("FITBIT").dataScope("STEPS").build(),
                        HealthDataConsent.builder().provider("FITBIT").dataScope("HEART_RATE").build(),
                        HealthDataConsent.builder().provider("FITBIT").dataScope("SPO2").build()
                ));
        when(healthDataService.saveObservations(eq(10L), any())).thenReturn(3);
        when(connectionRepository.findByUserIdOrderByProviderAsc(10L)).thenReturn(List.of(savedConn));
        when(consentRepository.findByUserIdAndRevokedAtIsNullOrderByProviderAscDataScopeAsc(10L))
                .thenReturn(List.of(HealthDataConsent.builder().provider("FITBIT").dataScope("STEPS").build()));

        HealthProviderStatusDto status = syncService.completeOAuthCallback(
                10L, "FITBIT", "auth-code-1", connect.state(), "https://app.manacommunity.com/healthguard/connected-health");

        assertThat(status.status()).isEqualTo("CONNECTED");
        assertThat(status.externalUserId()).isEqualTo("FBUSER99");
        verify(healthDataService).saveObservations(eq(10L), argThat(b -> b.getObservations().size() == 3));
        fitbitServer.verify();

        // Challenge verification
        assertThat(syncService.verifyFitbitChallenge("verify-123")).isTrue();
        assertThat(syncService.verifyFitbitChallenge("wrong")).isFalse();

        // Webhook signature verification (invalid signature fails)
        assertThatThrownBy(() -> syncService.handleFitbitWebhook("bad-sig", "[]"))
                .isInstanceOf(ResponseStatusException.class);

        // Valid HMAC-SHA1 webhook signature triggers sync
        String webhookBody = "[{\"collectionType\":\"activities\",\"ownerId\":\"FBUSER99\"}]";
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec("fb-secret-1&".getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
        String validSig = Base64.getEncoder().encodeToString(mac.doFinal(webhookBody.getBytes(StandardCharsets.UTF_8)));

        when(connectionRepository.findByProviderAndExternalUserId("FITBIT", "FBUSER99"))
                .thenReturn(List.of(savedConn));
        fitbitServer.reset();
        fitbitServer.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                org.hamcrest.Matchers.containsString("/1/user/-/activities/steps/date/")))
                .andRespond(withSuccess("{\"activities-steps\":[]}", MediaType.APPLICATION_JSON));
        fitbitServer.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                org.hamcrest.Matchers.containsString("/1/user/-/activities/heart/date/")))
                .andRespond(withSuccess("{\"activities-heart\":[]}", MediaType.APPLICATION_JSON));
        fitbitServer.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(
                org.hamcrest.Matchers.containsString("/1/user/-/spo2/date/")))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        int syncedUsers = syncService.handleFitbitWebhook(validSig, webhookBody);
        assertThat(syncedUsers).isEqualTo(1);
    }

    @Test
    @DisplayName("Rejects OAuth callback if state belongs to another user")
    void rejectsTamperedOrCrossUserOAuthState() {
        properties.getGoogleFit().setClientId("gf-client");
        properties.getGoogleFit().setClientSecret("gf-secret");

        ProviderConnectUrlResponse connect = syncService.createAuthorizationUrl(
                10L, "GOOGLE_FIT", "http://localhost:5173/healthguard/connected-health");

        assertThatThrownBy(() -> syncService.completeOAuthCallback(
                99L, "GOOGLE_FIT", "code-1", connect.state(), "http://localhost:5173/healthguard/connected-health"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match");
    }

    @Test
    @DisplayName("Refreshes expired Google Fit token and ingests aggregated steps")
    void googleFitTokenRefreshAndSync() {
        properties.getGoogleFit().setClientId("gf-client");
        properties.getGoogleFit().setClientSecret("gf-secret");

        WearableProviderConnection conn = WearableProviderConnection.builder()
                .userId(22L).provider("GOOGLE_FIT").connectionMode("CLOUD_OAUTH")
                .status("CONNECTED").accessToken("old-tok").refreshToken("gf-ref-1")
                .tokenExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5))
                .build();

        when(connectionRepository.findByUserIdAndProvider(22L, "GOOGLE_FIT")).thenReturn(Optional.of(conn));
        when(consentRepository.findByUserIdAndProviderAndRevokedAtIsNull(22L, "GOOGLE_FIT"))
                .thenReturn(List.of(HealthDataConsent.builder().provider("GOOGLE_FIT").dataScope("STEPS").build()));
        when(healthDataService.saveObservations(eq(22L), any())).thenReturn(1);

        gfitServer.expect(requestTo("https://oauth2.googleapis.com/token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"access_token":"new-gf-tok","expires_in":3600,"scope":"https://www.googleapis.com/auth/fitness.activity.read"}
                        """, MediaType.APPLICATION_JSON));

        gfitServer.expect(requestTo("https://www.googleapis.com/fitness/v1/users/me/dataset:aggregate"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {
                          "bucket": [{
                            "startTimeMillis": "1765152000000",
                            "endTimeMillis": "1765238400000",
                            "dataset": [{
                              "point": [{
                                "dataTypeName": "com.google.step_count.delta",
                                "value": [{"intVal": 5320}]
                              }]
                            }]
                          }]
                        }
                        """, MediaType.APPLICATION_JSON));

        ProviderSyncResponse res = syncService.syncProvider(22L, "GOOGLE_FIT");
        assertThat(res.status()).isEqualTo("SUCCEEDED");
        assertThat(res.recordsIngested()).isEqualTo(1);
        gfitServer.verify();
    }
}
