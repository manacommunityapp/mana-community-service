package com.manacommunity.api.healthguard.service;

import com.manacommunity.api.healthguard.entity.EmergencyIncident;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.IncidentStatus;
import com.manacommunity.api.healthguard.repository.EmergencyIncidentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class HealthGuardEscalationScheduler {

    private final EmergencyIncidentRepository incidentRepository;
    private final HealthGuardService healthGuardService;

    /** Escalate ACTIVE incidents that have gone unacknowledged for 10+ minutes. */
    @Scheduled(fixedDelay = 60_000)
    public void escalateUnacknowledgedIncidents() {
        LocalDateTime threshold = LocalDateTime.now().minusMinutes(10);
        List<EmergencyIncident> stale =
                incidentRepository.findByStatusAndTriggeredAtBefore(IncidentStatus.ACTIVE, threshold);

        for (EmergencyIncident incident : stale) {
            log.warn("HealthGuard: escalating incident {} (user {}) — no acknowledgement after 10 min",
                    incident.getId(), incident.getUserId());
            try {
                healthGuardService.escalateUnanswered(incident);
            } catch (RuntimeException e) {
                // One that fails must not stop the others; it is tried again next minute.
                log.error("HealthGuard: could not escalate incident {}", incident.getId(), e);
            }
        }
    }
}
