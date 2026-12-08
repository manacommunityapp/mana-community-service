package com.manacommunity.api.healthguard.service;

import com.manacommunity.api.healthguard.dto.HealthDataConsentDto;
import com.manacommunity.api.healthguard.dto.HealthDataConsentRequest;
import com.manacommunity.api.healthguard.dto.HealthObservationBatchRequest;
import com.manacommunity.api.healthguard.dto.HealthObservationDto;
import com.manacommunity.api.healthguard.dto.WearableHealthEventDto;
import com.manacommunity.api.healthguard.entity.HealthDataConsent;
import com.manacommunity.api.healthguard.entity.HealthObservation;
import com.manacommunity.api.healthguard.entity.WearableProviderConnection;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.WearableEventType;
import com.manacommunity.api.healthguard.provider.HealthProviderCatalog;
import com.manacommunity.api.healthguard.repository.HealthDataConsentRepository;
import com.manacommunity.api.healthguard.repository.HealthObservationRepository;
import com.manacommunity.api.healthguard.repository.WearableProviderConnectionRepository;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class HealthDataService {

    private static final BigDecimal HIGH_HR_THRESHOLD = BigDecimal.valueOf(150);
    private static final BigDecimal LOW_HR_THRESHOLD = BigDecimal.valueOf(45);
    private static final BigDecimal LOW_SPO2_THRESHOLD = BigDecimal.valueOf(92);

    private final HealthDataConsentRepository consentRepository;
    private final HealthObservationRepository observationRepository;
    private final WearableProviderConnectionRepository connectionRepository;
    private final HealthGuardService healthGuardService;

    public HealthDataService(HealthDataConsentRepository consentRepository,
                             HealthObservationRepository observationRepository) {
        this(consentRepository, observationRepository, null, null);
    }

    @Autowired
    public HealthDataService(HealthDataConsentRepository consentRepository,
                             HealthObservationRepository observationRepository,
                             WearableProviderConnectionRepository connectionRepository,
                             HealthGuardService healthGuardService) {
        this.consentRepository = consentRepository;
        this.observationRepository = observationRepository;
        this.connectionRepository = connectionRepository;
        this.healthGuardService = healthGuardService;
    }

    @Transactional
    public List<HealthDataConsentDto> saveConsents(Long userId, HealthDataConsentRequest request) {
        String provider = HealthProviderCatalog.normalizeProvider(request.getProvider());
        String version = request.getConsentVersion().trim();
        Set<String> grantedScopes = request.getGrantedScopes().stream()
                .map(HealthProviderCatalog::normalizeScope)
                .collect(Collectors.toSet());

        OffsetDateTime now = OffsetDateTime.now();
        consentRepository.findByUserIdAndProviderAndRevokedAtIsNull(userId, provider)
                .forEach(consent -> consent.setRevokedAt(now));
        for (String scope : grantedScopes) {
            HealthDataConsent consent = consentRepository
                    .findByUserIdAndProviderAndDataScopeAndConsentVersion(userId, provider, scope, version)
                    .orElseGet(() -> HealthDataConsent.builder()
                            .userId(userId).provider(provider).dataScope(scope).consentVersion(version).build());
            consent.setGrantedAt(now);
            consent.setRevokedAt(null);
            consentRepository.save(consent);
        }

        if (connectionRepository != null) {
            HealthProviderCatalog.ProviderSpec spec = HealthProviderCatalog.getSpec(provider);
            WearableProviderConnection conn = connectionRepository.findByUserIdAndProvider(userId, provider)
                    .orElseGet(() -> WearableProviderConnection.builder()
                            .userId(userId)
                            .provider(provider)
                            .connectionMode(spec.connectionMode())
                            .status(HealthProviderCatalog.MODE_DEVICE_BRIDGE.equals(spec.connectionMode())
                                    ? "CONNECTED" : "DISCONNECTED")
                            .build());
            conn.setGrantedScopes(String.join(",", grantedScopes));
            if (HealthProviderCatalog.MODE_DEVICE_BRIDGE.equals(spec.connectionMode())
                    && "DISCONNECTED".equals(conn.getStatus())) {
                conn.setStatus("CONNECTED");
            }
            connectionRepository.save(conn);
        }

        return getConsents(userId);
    }

    public List<HealthDataConsentDto> getConsents(Long userId) {
        return consentRepository.findByUserIdAndRevokedAtIsNullOrderByProviderAscDataScopeAsc(userId)
                .stream().map(c -> HealthDataConsentDto.builder()
                        .provider(c.getProvider()).scope(c.getDataScope())
                        .consentVersion(c.getConsentVersion()).grantedAt(c.getGrantedAt())
                        .revokedAt(c.getRevokedAt()).build())
                .toList();
    }

    @Transactional
    public void revokeConsent(Long userId, String providerName, String scopeName) {
        String provider = HealthProviderCatalog.normalizeProvider(providerName);
        String scope = HealthProviderCatalog.normalizeScope(scopeName);
        consentRepository.findByUserIdAndRevokedAtIsNullOrderByProviderAscDataScopeAsc(userId).stream()
                .filter(c -> c.getProvider().equals(provider) && c.getDataScope().equals(scope))
                .forEach(c -> c.setRevokedAt(OffsetDateTime.now()));

        if (connectionRepository != null) {
            List<String> remainingScopes = consentRepository.findByUserIdAndProviderAndRevokedAtIsNull(userId, provider)
                    .stream().map(HealthDataConsent::getDataScope).filter(s -> !s.equals(scope)).toList();
            connectionRepository.findByUserIdAndProvider(userId, provider).ifPresent(conn -> {
                conn.setGrantedScopes(String.join(",", remainingScopes));
                if (remainingScopes.isEmpty()
                        && HealthProviderCatalog.MODE_DEVICE_BRIDGE.equals(conn.getConnectionMode())) {
                    conn.setStatus("DISCONNECTED");
                }
                connectionRepository.save(conn);
            });
        }
    }

    @Transactional
    public int saveObservations(Long userId, HealthObservationBatchRequest request) {
        String provider = HealthProviderCatalog.normalizeProvider(request.getProvider());

        for (HealthObservationBatchRequest.Observation input : request.getObservations()) {
            String type = HealthProviderCatalog.normalizeObservationType(input.getType());
            String scope = HealthProviderCatalog.scopeForObservationType(type);
            if (!consentRepository.existsByUserIdAndProviderAndDataScopeAndRevokedAtIsNull(userId, provider, scope)) {
                throw new IllegalStateException("Active consent is required for " + scope + " on " + provider);
            }
            if (input.getEndedAt().isBefore(input.getStartedAt())) {
                throw new IllegalArgumentException("Observation end time cannot precede its start time");
            }

            Optional<HealthObservation> existing = observationRepository
                    .findByUserIdAndProviderAndSourceRecordId(userId, provider, input.getSourceRecordId());
            boolean isNew = existing.isEmpty();

            HealthObservation observation = existing.orElseGet(() -> HealthObservation.builder()
                    .userId(userId).provider(provider).sourceRecordId(input.getSourceRecordId()).build());
            observation.setSourceApp(input.getSourceApp());
            observation.setObservationType(type);
            observation.setNumericValue(input.getNumericValue());
            observation.setUnit(input.getUnit());
            observation.setStartedAt(input.getStartedAt());
            observation.setEndedAt(input.getEndedAt());
            observationRepository.save(observation);

            if (isNew) {
                maybeRecordThresholdAlert(userId, type, input);
            }
        }

        if (connectionRepository != null) {
            HealthProviderCatalog.ProviderSpec spec = HealthProviderCatalog.getSpec(provider);
            WearableProviderConnection conn = connectionRepository.findByUserIdAndProvider(userId, provider)
                    .orElseGet(() -> WearableProviderConnection.builder()
                            .userId(userId)
                            .provider(provider)
                            .connectionMode(spec.connectionMode())
                            .build());
            conn.setStatus("CONNECTED");
            conn.setLastSyncedAt(OffsetDateTime.now());
            conn.setLastSyncStatus("SUCCEEDED");
            conn.setLastSyncError(null);
            long prevTotal = conn.getRecordsSyncedTotal() != null ? conn.getRecordsSyncedTotal() : 0L;
            conn.setRecordsSyncedTotal(prevTotal + request.getObservations().size());
            connectionRepository.save(conn);
        }

        return request.getObservations().size();
    }

    private void maybeRecordThresholdAlert(Long userId, String type, HealthObservationBatchRequest.Observation input) {
        if (healthGuardService == null || input.getNumericValue() == null) return;
        try {
            BigDecimal val = input.getNumericValue();
            if ("HEART_RATE".equals(type)) {
                if (val.compareTo(HIGH_HR_THRESHOLD) > 0) {
                    healthGuardService.submitWearableEvent(userId, WearableHealthEventDto.builder()
                            .eventType(WearableEventType.HIGH_HEART_RATE)
                            .heartRateBpm(val.intValue())
                            .rawData("provider_observation:" + input.getSourceRecordId())
                            .eventAt(input.getEndedAt().toLocalDateTime())
                            .build());
                } else if (val.compareTo(LOW_HR_THRESHOLD) < 0 && val.signum() > 0) {
                    healthGuardService.submitWearableEvent(userId, WearableHealthEventDto.builder()
                            .eventType(WearableEventType.LOW_HEART_RATE)
                            .heartRateBpm(val.intValue())
                            .rawData("provider_observation:" + input.getSourceRecordId())
                            .eventAt(input.getEndedAt().toLocalDateTime())
                            .build());
                }
            } else if ("SPO2".equals(type) && val.compareTo(LOW_SPO2_THRESHOLD) < 0 && val.signum() > 0) {
                healthGuardService.submitWearableEvent(userId, WearableHealthEventDto.builder()
                        .eventType(WearableEventType.LOW_SPO2)
                        .spo2Percent(val)
                        .rawData("provider_observation:" + input.getSourceRecordId())
                        .eventAt(input.getEndedAt().toLocalDateTime())
                        .build());
            }
        } catch (Exception ex) {
            log.debug("Threshold wearable alert skipped for user {}: {}", userId, ex.getMessage());
        }
    }

    public List<HealthObservationDto> getObservations(Long userId, OffsetDateTime from, OffsetDateTime to) {
        return getObservations(userId, from, to, null);
    }

    public List<HealthObservationDto> getObservations(Long userId, OffsetDateTime from, OffsetDateTime to, String provider) {
        if (from == null || to == null || !to.isAfter(from)) {
            throw new IllegalArgumentException("A valid from/to range is required");
        }
        List<HealthObservation> rows = StringUtils.hasText(provider)
                ? observationRepository.findByUserIdAndProviderAndStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtDesc(
                        userId, HealthProviderCatalog.normalizeProvider(provider), from, to)
                : observationRepository.findByUserIdAndStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtDesc(
                        userId, from, to);

        return rows.stream().map(o -> HealthObservationDto.builder()
                        .id(o.getId()).provider(o.getProvider()).sourceRecordId(o.getSourceRecordId())
                        .sourceApp(o.getSourceApp()).type(o.getObservationType()).numericValue(o.getNumericValue())
                        .unit(o.getUnit()).startedAt(o.getStartedAt()).endedAt(o.getEndedAt())
                        .lastReceivedAt(o.getUpdatedAt()).build())
                .toList();
    }

    @Transactional
    public long deleteObservations(Long userId, String scopeName) {
        String scope = HealthProviderCatalog.normalizeScope(scopeName);
        String type = HealthProviderCatalog.observationTypeForScope(scope);
        return observationRepository.deleteByUserIdAndObservationType(userId, type);
    }
}
