package com.manacommunity.api.notification.adapter;
import com.manacommunity.api.notification.entity.DeviceToken;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.repository.DeviceTokenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
@Deprecated(forRemoval = true)
@Component
@Profile("!prod")
@ConditionalOnProperty(name = "app.notification.legacy-engine.enabled", havingValue = "true")
@RequiredArgsConstructor
public class PushChannelAdapter implements ChannelAdapter {
    private final DeviceTokenRepository deviceTokenRepository;
    @Override
    public String send(NotificationOutbox outbox, String title, String body) {
        throw new UnsupportedOperationException(
                "Legacy synthetic PushChannelAdapter is disabled; use UnifiedNotificationService");
    }
    public void registerToken(Long userId, String token, String platform) {
        DeviceToken dt = new DeviceToken();
        dt.setUserId(userId);
        dt.setToken(token);
        dt.setPlatform(platform);
        deviceTokenRepository.save(dt);
    }
    public void invalidateToken(String token) {
        deviceTokenRepository.deleteByToken(token);
    }
}
