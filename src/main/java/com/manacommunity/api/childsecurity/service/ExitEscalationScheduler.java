package com.manacommunity.api.childsecurity.service;

import com.manacommunity.api.childsecurity.entity.ChildExitRequest;
import com.manacommunity.api.childsecurity.entity.EscalationLog;
import com.manacommunity.api.childsecurity.repository.ChildExitRequestRepository;
import com.manacommunity.api.childsecurity.repository.EscalationLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Objects;

/** Moves unanswered child-exit requests to the next guardian once their timeout passes. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExitEscalationScheduler {

    private static final int DEFAULT_TIMEOUT_SECONDS = 60;

    private final ChildExitRequestRepository exitRepo;
    private final EscalationLogRepository escalationRepo;
    private final ExitEscalationStateMachine stateMachine;

    @Scheduled(fixedDelayString = "${app.child-safety.escalation-sweep-ms:15000}",
            initialDelayString = "${app.child-safety.escalation-sweep-ms:15000}")
    public void escalateUnanswered() {
        sweep(LocalDateTime.now());
    }

    void sweep(LocalDateTime now) {
        for (ChildExitRequest request : exitRepo.findPendingRequests()) {
            try {
                int timeout = request.getEscalationTimeoutSeconds() > 0
                        ? request.getEscalationTimeoutSeconds() : DEFAULT_TIMEOUT_SECONDS;
                LocalDateTime lastAttempt = escalationRepo.findByExitRequestIdOrderByAttemptNumber(request.getId())
                        .stream()
                        .map(EscalationLog::getInitiatedAt)
                        .filter(Objects::nonNull)
                        .max(LocalDateTime::compareTo)
                        .orElse(request.getRequestedAt());
                if (lastAttempt != null && !lastAttempt.plusSeconds(timeout).isAfter(now)) {
                    stateMachine.processTimeout(request.getId());
                }
            } catch (Exception e) {
                log.error("Could not escalate child exit request {}: {}", request.getId(), e.getMessage());
            }
        }
    }
}
