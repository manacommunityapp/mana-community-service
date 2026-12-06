package com.manacommunity.api.emergency.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.safety.alert.SafetyAlertDispatcher;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmergencyBroadcastService {

    private static final int MAX_LENGTH = 500;

    private final AppUserRepository users;
    private final SafetyAlertDispatcher dispatcher;
    private final ApplicationEventPublisher events;

    /** Queues the message for every active member of the society and says how many that is. */
    @Transactional
    public Map<String, Object> broadcast(AppUser sender, Long communityId, String message, String severity,
                                         List<String> channels) {
        if (message == null || message.isBlank()) {
            throw new InvalidInputException("The emergency message is empty.");
        }
        if (message.length() > MAX_LENGTH) {
            throw new InvalidInputException("Keep an emergency message within " + MAX_LENGTH + " characters.");
        }
        Long senderId = sender != null ? sender.getId() : null;
        List<Long> recipients = users.findByCommunityIdAndIsActiveTrue(communityId).stream()
                .map(AppUser::getId)
                .filter(id -> !id.equals(senderId))
                .toList();
        boolean sms = channels != null && channels.stream().anyMatch("SMS"::equalsIgnoreCase);
        events.publishEvent(new EmergencyBroadcastRequested(communityId, senderId, message.trim(),
                severity == null ? "HIGH" : severity, sms, recipients));
        return Map.of("status", recipients.isEmpty() ? "NO_RECIPIENTS" : "BROADCAST_QUEUED",
                "broadcastId", UUID.randomUUID().toString(),
                "communityId", communityId,
                "recipients", recipients.size(),
                "message", message.trim(),
                "severity", severity == null ? "HIGH" : severity);
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void deliver(EmergencyBroadcastRequested broadcast) {
        long reached = broadcast.recipientIds().stream()
                .filter(userId -> dispatcher.alert(userId, NotificationCategory.EMERGENCY_SOS,
                        "EMERGENCY: " + broadcast.severity(), broadcast.message(),
                        Map.of("type", "EMERGENCY_BROADCAST"), "/emergency", broadcast.alsoBySms()))
                .count();
        log.warn("Emergency broadcast in community {} accepted for {} of {} members",
                broadcast.communityId(), reached, broadcast.recipientIds().size());
    }
}
