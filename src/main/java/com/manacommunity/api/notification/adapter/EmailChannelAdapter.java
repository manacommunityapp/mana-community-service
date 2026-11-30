package com.manacommunity.api.notification.adapter;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
@Slf4j
@Component
@RequiredArgsConstructor
public class EmailChannelAdapter implements ChannelAdapter {
    private final JavaMailSender mailSender;
    @Override
    public String send(NotificationOutbox outbox, String title, String body) {
        log.info("Email → recipientId={} subject={}", outbox.getRecipientId(), title);
        return "email-" + outbox.getId();
    }
}
