package com.manacommunity.api.notification.service;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.enums.*;
import com.manacommunity.api.notification.repository.NotificationOutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {
    private final NotificationOutboxRepository outboxRepository;
    private final DeduplicationService dedupService;
    private final RateLimiterService rateLimiter;
    private final NotificationPreferenceService preferenceService;
    private final NotificationEngineService engineService;
    private final ObjectMapper objectMapper;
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
        String dataJson = toJson(request.data());
        String contentHash = dedupService.computeContentHash(request.templateCode(), request.recipientId(), dataJson);
        if (dedupService.isDuplicate(request.deduplicationKey(), contentHash, request.recipientId())) {
            log.debug("Notification deduped: key={}", request.deduplicationKey());
            return;
        }
        for (NotificationChannel channel : request.channels()) {
            if (!preferenceService.isAllowed(request.recipientId(), channel, request.category(), request.priority())) {
                log.debug("Notification blocked by preference: user={} channel={}", request.recipientId(), channel);
                continue;
            }
            if (rateLimiter.isRateLimited(request.recipientId(), request.priority())) {
                log.debug("Rate limited: user={}", request.recipientId());
                continue;
            }
            NotificationOutbox outbox = new NotificationOutbox();
            outbox.setRecipientId(request.recipientId());
            outbox.setTemplateCode(request.templateCode());
            outbox.setChannel(channel);
            outbox.setPriority(request.priority());
            outbox.setCategory(request.category());
            outbox.setTemplateData(dataJson);
            outbox.setDeduplicationKey(request.deduplicationKey());
            outbox.setContentHash(contentHash);
            outbox.setStatus(DeliveryStatus.QUEUED);
            outbox.setCommunityId(request.communityId());
            outboxRepository.save(outbox);
            if (request.priority() == NotificationPriority.CRITICAL) {
                engineService.dispatch(outbox);
            }
        }
    }
    private String toJson(Object obj) {
        try { return obj != null ? objectMapper.writeValueAsString(obj) : null; }
        catch (Exception e) { return null; }
    }
}
