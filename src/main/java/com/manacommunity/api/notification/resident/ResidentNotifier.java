package com.manacommunity.api.notification.resident;

import com.manacommunity.api.model.NotificationCategory;
import com.manacommunity.api.model.NotificationPriority;
import com.manacommunity.api.model.NotificationType;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.service.NotificationManagementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Map;

/** Puts a message in a resident's inbox and pushes it to their devices. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResidentNotifier {

    private final NotificationManagementService inbox;
    private final UnifiedNotificationService orchestrator;

    /** @return true once the message is in the resident's inbox; push on top of that is best effort. */
    public boolean notify(ResidentNoticeRequested notice) {
        try {
            inbox.createNotification(notice.userId(), NotificationType.GENERAL, NotificationCategory.COMMUNITY,
                    notice.title(), notice.body(), notice.actionUrl(), null, null,
                    NotificationPriority.HIGH, null, notice.communityId());
        } catch (Exception e) {
            log.error("Could not notify user {} \"{}\": {}", notice.userId(), notice.title(), e.getMessage());
            return false;
        }
        try {
            orchestrator.orchestrate(UnifiedNotificationRequest.builder()
                    .recipientUserId(notice.userId())
                    .category(NotificationEnums.NotificationCategory.GENERAL)
                    .explicitChannels(List.of(NotificationEnums.NotificationChannel.PUSH))
                    .title(notice.title())
                    .body(notice.body())
                    .actionUrl(notice.actionUrl())
                    // A push carries only its data, so the address goes there too: the app opens it on a tap.
                    .data(notice.actionUrl() == null ? null : Map.of("actionUrl", notice.actionUrl()))
                    .build());
        } catch (Exception e) {
            log.warn("Push to user {} failed (inbox message kept): {}", notice.userId(), e.getMessage());
        }
        return true;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(ResidentNoticeRequested notice) {
        notify(notice);
    }
}
