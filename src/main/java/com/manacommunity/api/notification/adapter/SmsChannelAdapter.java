package com.manacommunity.api.notification.adapter;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
@Slf4j
@Component
public class SmsChannelAdapter implements ChannelAdapter {
    @Override
    public String send(NotificationOutbox outbox, String title, String body) {
        log.info("SMS → recipientId={} body={}", outbox.getRecipientId(), body);
        return "sms-" + outbox.getId();
    }
}
