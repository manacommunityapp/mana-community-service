package com.manacommunity.api.education.service;

import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.DeliveryStrategy;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;

/** Delivers persisted education notifications asynchronously after DB transaction commit. */
@Slf4j
@Component
@RequiredArgsConstructor
public class EducationNotificationDeliveryListener {
    private final UnifiedNotificationService notifications;

    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNotificationSaved(EducationNotificationDeliveryEvent event) {
        try {
            notifications.orchestrate(UnifiedNotificationRequest.builder()
                    .recipientUserId(event.recipientUserId())
                    .category(NotificationCategory.COMMUNITY_NOTICE)
                    .priority(NotificationPriority.NORMAL)
                    .strategy(DeliveryStrategy.PREFERENCE_BASED)
                    .title(event.title())
                    .body(event.body())
                    .data(Map.of(
                            "educationNotificationId", event.notificationId() == null ? 0L : event.notificationId(),
                            "institutionId", event.institutionId(),
                            "studentId", event.studentId(),
                            "referenceType", event.referenceType() == null ? "" : event.referenceType(),
                            "referenceId", event.referenceId() == null ? 0L : event.referenceId()
                    ))
                    .actionUrl("/education/parents/dashboard")
                    .build());
        } catch (Exception ex) {
            log.warn("Async delivery failed for education notification {}: {}", event.notificationId(), ex.getMessage());
        }
    }
}
