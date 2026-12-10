package com.manacommunity.api.notification.scheduler;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.enums.NotificationPriority;
import com.manacommunity.api.notification.repository.NotificationOutboxRepository;
import com.manacommunity.api.notification.service.NotificationEngineService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
@Deprecated(forRemoval = true)
@Slf4j
@Component
@Profile("!prod")
@ConditionalOnProperty(name = "app.notification.legacy-engine.enabled", havingValue = "true")
@RequiredArgsConstructor
public class NotificationOutboxProcessor {
    private static final int BATCH_SIZE = 100;
    private final NotificationOutboxRepository outboxRepository;
    private final NotificationEngineService engineService;
    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void processHighPriority() {
        LocalDateTime now = LocalDateTime.now();
        List<NotificationOutbox> items = outboxRepository.findPendingByPriority(NotificationPriority.HIGH, now);
        items.stream().limit(BATCH_SIZE).forEach(engineService::dispatch);
    }
    @Scheduled(fixedDelay = 15000)
    @Transactional
    public void processNormalAndLow() {
        LocalDateTime now = LocalDateTime.now();
        List<NotificationOutbox> items = outboxRepository.findAllPending(now);
        items.stream().filter(o -> o.getPriority() == NotificationPriority.NORMAL || o.getPriority() == NotificationPriority.LOW)
                .limit(BATCH_SIZE).forEach(engineService::dispatch);
    }
}
