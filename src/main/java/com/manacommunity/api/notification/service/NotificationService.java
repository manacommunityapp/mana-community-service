package com.manacommunity.api.notification.service;
import com.manacommunity.api.notification.enums.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;
@Deprecated(forRemoval = true)
@Slf4j
@Service
@Profile("!prod")
@ConditionalOnProperty(name = "app.notification.legacy-engine.enabled", havingValue = "true")
@RequiredArgsConstructor
public class NotificationService {
    public record NotificationRequest(
            Long recipientId,
            String templateCode,
            List<NotificationChannel> channels,
            NotificationPriority priority,
            NotificationCategory category,
            Map<String, String> data,
            String deduplicationKey,
            Long communityId) {}
    @Transactional
    public void send(NotificationRequest request) {
        throw new IllegalStateException(
                "Legacy NotificationService is disabled; use UnifiedNotificationService instead");
    }
}
