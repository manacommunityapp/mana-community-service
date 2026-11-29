package com.manacommunity.api.notification.service;
import com.manacommunity.api.notification.enums.NotificationPriority;
import com.manacommunity.api.notification.repository.NotificationOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
@Service
@RequiredArgsConstructor
public class RateLimiterService {
    private static final int MAX_PER_HOUR = 10;
    private final NotificationOutboxRepository outboxRepository;
    public boolean isRateLimited(Long userId, NotificationPriority priority) {
        if (priority == NotificationPriority.CRITICAL) return false;
        long count = outboxRepository.countRecentForUser(userId, LocalDateTime.now().minusHours(1));
        return count >= MAX_PER_HOUR;
    }
}
