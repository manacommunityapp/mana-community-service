package com.manacommunity.api.notification.adapter;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
@Deprecated(forRemoval = true)
@Component
@Profile("!prod")
@ConditionalOnProperty(name = "app.notification.legacy-engine.enabled", havingValue = "true")
@RequiredArgsConstructor
public class EmailChannelAdapter implements ChannelAdapter {
    private final JavaMailSender mailSender;
    @Override
    public String send(NotificationOutbox outbox, String title, String body) {
        throw new UnsupportedOperationException(
                "Legacy synthetic EmailChannelAdapter is disabled; use UnifiedNotificationService");
    }
}
