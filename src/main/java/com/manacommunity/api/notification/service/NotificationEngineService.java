package com.manacommunity.api.notification.service;
import com.manacommunity.api.notification.entity.NotificationAttempt;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.enums.DeliveryStatus;
import com.manacommunity.api.notification.repository.NotificationAttemptRepository;
import com.manacommunity.api.notification.repository.NotificationOutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
/**
 * @deprecated Legacy outbox engine backed by synthetic adapters. Disabled by default and excluded
 * from production; active workflows must use {@code UnifiedNotificationService}.
 */
@Deprecated(forRemoval = true)
@Slf4j
@Service
@Profile("!prod")
@ConditionalOnProperty(name = "app.notification.legacy-engine.enabled", havingValue = "true")
@RequiredArgsConstructor
public class NotificationEngineService {
    private final NotificationOutboxRepository outboxRepository;
    private final NotificationAttemptRepository attemptRepository;
    @Transactional
    public void dispatch(NotificationOutbox outbox) {
        if (outbox != null && outboxRepository != null && attemptRepository != null) {
            outbox.setStatus(DeliveryStatus.FAILED);
            outboxRepository.save(outbox);
            recordAttempt(outbox, DeliveryStatus.FAILED, null,
                    "Legacy NotificationEngineService is disabled; route via UnifiedNotificationService");
        }
        throw new IllegalStateException(
                "Legacy NotificationEngineService is disabled; use UnifiedNotificationService instead");
    }
    private void recordAttempt(NotificationOutbox outbox, DeliveryStatus status, String msgId, String response) {
        NotificationAttempt attempt = new NotificationAttempt();
        attempt.setOutboxId(outbox.getId());
        attempt.setChannel(outbox.getChannel());
        attempt.setAttemptNumber(outbox.getAttemptCount() + 1);
        attempt.setStatus(status);
        attempt.setProviderMessageId(msgId);
        attempt.setProviderResponse(response);
        attemptRepository.save(attempt);
    }
}
