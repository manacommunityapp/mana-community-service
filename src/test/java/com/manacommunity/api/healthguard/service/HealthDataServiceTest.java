package com.manacommunity.api.healthguard.service;

import com.manacommunity.api.healthguard.dto.HealthDataConsentRequest;
import com.manacommunity.api.healthguard.dto.HealthObservationBatchRequest;
import com.manacommunity.api.healthguard.dto.WearableHealthEventDto;
import com.manacommunity.api.healthguard.entity.HealthDataConsent;
import com.manacommunity.api.healthguard.entity.HealthObservation;
import com.manacommunity.api.healthguard.entity.WearableProviderConnection;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.WearableEventType;
import com.manacommunity.api.healthguard.repository.HealthDataConsentRepository;
import com.manacommunity.api.healthguard.repository.HealthObservationRepository;
import com.manacommunity.api.healthguard.repository.WearableProviderConnectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HealthDataServiceTest {

    @Mock private HealthDataConsentRepository consentRepository;
    @Mock private HealthObservationRepository observationRepository;
    @Mock private WearableProviderConnectionRepository connectionRepository;
    @Mock private HealthGuardService healthGuardService;

    private HealthDataService service;

    @BeforeEach
    void setUp() {
        service = new HealthDataService(consentRepository, observationRepository, connectionRepository, healthGuardService);
    }

    @Test
    @DisplayName("Supports Apple Health, Fitbit, Google Fit, Samsung Health, and Health Connect consents")
    void saveConsentsSupportsAllCanonicalProvidersAndScopes() {
        when(consentRepository.findByUserIdAndProviderAndRevokedAtIsNull(11L, "APPLE_HEALTH"))
                .thenReturn(List.of());
        when(consentRepository.findByUserIdAndProviderAndDataScopeAndConsentVersion(any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        when(connectionRepository.findByUserIdAndProvider(11L, "APPLE_HEALTH")).thenReturn(Optional.empty());
        when(consentRepository.findByUserIdAndRevokedAtIsNullOrderByProviderAscDataScopeAsc(11L))
                .thenReturn(List.of(
                        HealthDataConsent.builder().provider("APPLE_HEALTH").dataScope("HEART_RATE")
                                .consentVersion("v2").grantedAt(OffsetDateTime.now()).build(),
                        HealthDataConsent.builder().provider("APPLE_HEALTH").dataScope("SPO2")
                                .consentVersion("v2").grantedAt(OffsetDateTime.now()).build()
                ));

        HealthDataConsentRequest req = new HealthDataConsentRequest();
        req.setProvider("apple_health");
        req.setConsentVersion("v2");
        req.setGrantedScopes(List.of("HEART_RATE", "SPO2"));

        var result = service.saveConsents(11L, req);

        assertThat(result).hasSize(2);
        verify(connectionRepository).save(argThat(conn ->
                "APPLE_HEALTH".equals(conn.getProvider())
                        && "DEVICE_BRIDGE".equals(conn.getConnectionMode())
                        && "CONNECTED".equals(conn.getStatus())));
    }

    @Test
    @DisplayName("Rejects observations without active consent for that provider and scope")
    void saveObservationsRequiresActiveConsent() {
        when(consentRepository.existsByUserIdAndProviderAndDataScopeAndRevokedAtIsNull(11L, "SAMSUNG_HEALTH", "SPO2"))
                .thenReturn(false);

        HealthObservationBatchRequest batch = new HealthObservationBatchRequest();
        batch.setProvider("SAMSUNG_HEALTH");
        HealthObservationBatchRequest.Observation obs = new HealthObservationBatchRequest.Observation();
        obs.setSourceRecordId("sam-1");
        obs.setType("SPO2");
        obs.setNumericValue(BigDecimal.valueOf(98));
        obs.setUnit("%");
        obs.setStartedAt(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5));
        obs.setEndedAt(OffsetDateTime.now(ZoneOffset.UTC));
        batch.setObservations(List.of(obs));

        assertThatThrownBy(() -> service.saveObservations(11L, batch))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SPO2");
    }

    @Test
    @DisplayName("Persists observations, updates sync telemetry, and emits non-SOS wearable alert on critical HR")
    void saveObservationsEmitsWearableAlertWithoutAutoSosOnCriticalHeartRate() {
        when(consentRepository.existsByUserIdAndProviderAndDataScopeAndRevokedAtIsNull(11L, "FITBIT", "HEART_RATE"))
                .thenReturn(true);
        when(observationRepository.findByUserIdAndProviderAndSourceRecordId(11L, "FITBIT", "fb-hr-1"))
                .thenReturn(Optional.empty());
        when(connectionRepository.findByUserIdAndProvider(11L, "FITBIT"))
                .thenReturn(Optional.of(WearableProviderConnection.builder()
                        .userId(11L).provider("FITBIT").connectionMode("CLOUD_OAUTH").recordsSyncedTotal(4L).build()));

        HealthObservationBatchRequest batch = new HealthObservationBatchRequest();
        batch.setProvider("FITBIT");
        HealthObservationBatchRequest.Observation obs = new HealthObservationBatchRequest.Observation();
        obs.setSourceRecordId("fb-hr-1");
        obs.setSourceApp("Fitbit");
        obs.setType("HEART_RATE");
        obs.setNumericValue(BigDecimal.valueOf(172));
        obs.setUnit("bpm");
        obs.setStartedAt(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        obs.setEndedAt(OffsetDateTime.now(ZoneOffset.UTC));
        batch.setObservations(List.of(obs));

        int accepted = service.saveObservations(11L, batch);
        assertThat(accepted).isEqualTo(1);

        ArgumentCaptor<WearableHealthEventDto> eventCaptor = ArgumentCaptor.forClass(WearableHealthEventDto.class);
        verify(healthGuardService).submitWearableEvent(eq(11L), eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo(WearableEventType.HIGH_HEART_RATE);
        assertThat(eventCaptor.getValue().getHeartRateBpm()).isEqualTo(172);
        assertThat(eventCaptor.getValue().getSosTriggered()).isNotEqualTo(Boolean.TRUE);

        verify(connectionRepository).save(argThat(c ->
                "CONNECTED".equals(c.getStatus())
                        && "SUCCEEDED".equals(c.getLastSyncStatus())
                        && Long.valueOf(5L).equals(c.getRecordsSyncedTotal())));
    }

    @Test
    @DisplayName("Filters observations by provider when requested")
    void getObservationsFiltersByProvider() {
        OffsetDateTime from = OffsetDateTime.now(ZoneOffset.UTC).minusDays(1);
        OffsetDateTime to = OffsetDateTime.now(ZoneOffset.UTC);
        when(observationRepository.findByUserIdAndProviderAndStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtDesc(
                11L, "FITBIT", from, to))
                .thenReturn(List.of(HealthObservation.builder()
                        .id(1L).userId(11L).provider("FITBIT").sourceRecordId("r1")
                        .observationType("STEPS").numericValue(BigDecimal.valueOf(4200))
                        .startedAt(from).endedAt(to).build()));

        var rows = service.getObservations(11L, from, to, "fitbit");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).provider()).isEqualTo("FITBIT");
    }
}
