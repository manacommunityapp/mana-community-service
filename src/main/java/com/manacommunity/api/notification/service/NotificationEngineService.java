package com.manacommunity.api.notification.service;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.notification.adapter.*;
import com.manacommunity.api.notification.entity.NotificationAttempt;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.entity.NotificationTemplate;
import com.manacommunity.api.notification.enums.DeliveryStatus;
import com.manacommunity.api.notification.enums.NotificationChannel;
import com.manacommunity.api.notification.repository.NotificationAttemptRepository;
import com.manacommunity.api.notification.repository.NotificationOutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.Map;
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationEngineService {
    private static final long[] BACKOFF_MS = {5_000, 30_000, 300_000};
    private final TemplateResolver templateResolver;
    private final NotificationOutboxRepository outboxRepository;
    private final NotificationAttemptRepository attemptRepository;
    private final PushChannelAdapter pushAdapter;
    private final SmsChannelAdapter smsAdapter;
    private final WhatsAppChannelAdapter whatsAppAdapter;
    private final EmailChannelAdapter emailAdapter;
    private final InAppChannelAdapter inAppAdapter;
    private final ObjectMapper objectMapper;
    @Transactional
    public void dispatch(NotificationOutbox outbox) {
        NotificationTemplate template = templateResolver.resolve(outbox.getTemplateCode(), outbox.getChannel(), "en");
        String title = outbox.getTemplateCode();
        String body = "";
        if (template != null) {
            Map<String, String> data = parseData(outbox.getTemplateData());
            title = templateResolver.interpolate(template.getTitleTemplate(), data);
            body = templateResolver.interpolate(template.getBodyTemplate(), data);
        }
        try {
            String msgId = adapterFor(outbox.getChannel()).send(outbox, title, body);
            outbox.setStatus(DeliveryStatus.SENT);
            outbox.setProcessedAt(LocalDateTime.now());
            outboxRepository.save(outbox);
            recordAttempt(outbox, DeliveryStatus.SENT, msgId, null);
        } catch (Exception e) {
            log.error("Dispatch failed for outbox {}: {}", outbox.getId(), e.getMessage());
            handleFailure(outbox, e.getMessage());
        }
    }
    private void handleFailure(NotificationOutbox outbox, String errorMsg) {
        int attempts = outbox.getAttemptCount() + 1;
        outbox.setAttemptCount(attempts);
        recordAttempt(outbox, DeliveryStatus.FAILED, null, errorMsg);
        if (attempts >= 3) {
            outbox.setStatus(DeliveryStatus.FAILED);
        } else {
            outbox.setNextAttemptAt(LocalDateTime.now().plusNanos(BACKOFF_MS[Math.min(attempts - 1, BACKOFF_MS.length - 1)] * 1_000_000L));
        }
        outboxRepository.save(outbox);
    }
    private void recordAttempt(NotificationOutbox outbox, DeliveryStatus status, String msgId, String response) {
        NotificationAttempt attempt = new NotificationAttempt();
        attempt.setOutboxId(outbox.getId());
        attempt.setChannel(outbox.getChannel());
        attempt.setAttemptNumber(outbox.getAttemptCount() + 1);
        attempt.setStatus(status);
        attempt.setProviderMessageId(msgId);
        attempt.setProviderResponse(response);
        attemptRepository.save(attempt);
    }
    private ChannelAdapter adapterFor(NotificationChannel channel) {
        return switch (channel) {
            case PUSH -> pushAdapter;
            case SMS -> smsAdapter;
            case WHATSAPP -> whatsAppAdapter;
            case EMAIL -> emailAdapter;
            case IN_APP -> inAppAdapter;
        };
    }
    private Map<String, String> parseData(String json) {
        try { return json != null ? objectMapper.readValue(json, new TypeReference<>() {}) : Map.of(); }
        catch (Exception e) { return Map.of(); }
    }
}
