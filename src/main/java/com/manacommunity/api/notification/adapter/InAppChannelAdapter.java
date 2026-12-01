package com.manacommunity.api.notification.adapter;
import com.manacommunity.api.notification.entity.InAppNotification;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.repository.InAppNotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
@Component
@RequiredArgsConstructor
public class InAppChannelAdapter implements ChannelAdapter {
    private final InAppNotificationRepository inAppRepository;
    @Override
    public String send(NotificationOutbox outbox, String title, String body) {
        InAppNotification n = new InAppNotification();
        n.setRecipientId(outbox.getRecipientId());
        n.setTitle(title);
        n.setBody(body);
        n.setCategory(outbox.getCategory());
        n.setDeduplicationKey(outbox.getDeduplicationKey());
        n.setOutboxId(outbox.getId());
        return "inapp-" + inAppRepository.save(n).getId();
    }
}
