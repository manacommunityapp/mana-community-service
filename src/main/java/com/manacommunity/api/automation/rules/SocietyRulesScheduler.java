package com.manacommunity.api.automation.rules;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
@Slf4j
public class SocietyRulesScheduler {

    private final SocietyRulesService rules;

    /** 10:00 every morning, India time. */
    @Scheduled(cron = "${app.automation.dues-reminder-cron:0 0 10 * * *}", zone = "Asia/Kolkata")
    public void duesReminders() {
        LocalDateTime now = LocalDateTime.now(SocietyRulesService.IST);
        for (Long id : rules.communityIds()) {
            try {
                rules.runDuesReminders(id, now);
            } catch (Exception e) {
                log.warn("Dues reminders failed for community {}: {}", id, e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.automation.overstay-delay-ms:600000}", initialDelay = 180000)
    public void overstayAlerts() {
        LocalDateTime now = LocalDateTime.now(SocietyRulesService.IST);
        for (Long id : rules.communityIds()) {
            try {
                rules.runOverstayAlerts(id, now);
            } catch (Exception e) {
                log.warn("Overstay alerts failed for community {}: {}", id, e.getMessage());
            }
        }
    }
}
