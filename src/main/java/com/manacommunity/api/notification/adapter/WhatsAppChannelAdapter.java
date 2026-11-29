package com.manacommunity.api.notification.adapter;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
@Slf4j
@Component
public class WhatsAppChannelAdapter implements ChannelAdapter {
    @Override
    public String send(NotificationOutbox outbox, String title, String body) {
        log.info("WhatsApp → recipientId={} body={}", outbox.getRecipientId(), body);
        return "wa-" + outbox.getId();
    }
}
