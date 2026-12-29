package com.manacommunity.api.calendar.service;

import com.manacommunity.api.calendar.entity.CalendarReminder;
import com.manacommunity.api.calendar.repository.CalendarReminderRepository;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationResult;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
@Slf4j
public class CalendarReminderScheduler {

    private final CalendarReminderRepository repo;

    @Autowired(required = false)
    private UnifiedNotificationService unifiedNotificationService;

    @Scheduled(fixedDelay = 60_000)
    public void processReminders() {
        Instant now = Instant.now();
        List<CalendarReminder> due = repo.findByRemindAtBeforeAndSentFalse(now);
        for (CalendarReminder r : due) {
            try {
                if (unifiedNotificationService == null) {
                    log.warn("[CalReminder] skipped id={} (UnifiedNotificationService not configured); leaving sent=false", r.getId());
                    continue;
                }
                UnifiedNotificationResult result = unifiedNotificationService.orchestrate(
                        UnifiedNotificationRequest.builder()
                                .recipientUserId(r.getUserId())
                                .category(NotificationCategory.GENERAL)
                                .priority(NotificationPriority.NORMAL)
                                .title("Upcoming calendar reminder")
                                .body("Reminder for " + r.getEventSource() + " (" + r.getRemindMinutesBefore() + " min before start).")
                                .data(Map.of(
                                        "eventSource", String.valueOf(r.getEventSource()),
                                        "sourceId", String.valueOf(r.getSourceId())
                                ))
                                .build()
                );
                if (result != null && (result.isOverallAccepted() || result.isDeliveryConfirmed())) {
                    r.setSent(true);
                    repo.save(r);
                    log.info("[CalReminder] dispatched id={} user={} accepted={} confirmed={}",
                            r.getId(), r.getUserId(), result.isOverallAccepted(), result.isDeliveryConfirmed());
                } else {
                    log.warn("[CalReminder] not accepted for id={} user={}; leaving sent=false", r.getId(), r.getUserId());
                }
            } catch (Exception e) {
                log.error("[CalReminder] failed for id={}", r.getId(), e);
            }
        }
    }
}
