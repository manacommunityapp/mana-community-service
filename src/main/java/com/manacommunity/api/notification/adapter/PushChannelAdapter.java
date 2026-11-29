package com.manacommunity.api.notification.adapter;
import com.manacommunity.api.notification.entity.DeviceToken;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.repository.DeviceTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import java.util.List;
@Slf4j
@Component
@RequiredArgsConstructor
public class PushChannelAdapter implements ChannelAdapter {
    private final DeviceTokenRepository deviceTokenRepository;
    @Override
    public String send(NotificationOutbox outbox, String title, String body) {
        List<DeviceToken> tokens = deviceTokenRepository.findByUserIdAndIsActiveTrue(outbox.getRecipientId());
        if (tokens.isEmpty()) { log.warn("No active device tokens for user {}", outbox.getRecipientId()); return null; }
        for (DeviceToken token : tokens) {
            log.info("FCM push → userId={} token={}... title={}", outbox.getRecipientId(), token.getToken().substring(0, Math.min(10, token.getToken().length())), title);
        }
        return "push-" + outbox.getId();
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
