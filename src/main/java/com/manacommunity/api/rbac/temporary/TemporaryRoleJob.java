package com.manacommunity.api.rbac.temporary;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Consumer;

/**
 * Reminds people of temporary roles about to end, and records those that have ended. Access itself does not wait for
 * this: a role stops applying at its end. It runs in the daytime only, because it sends messages.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TemporaryRoleJob {

    private final TemporaryRoleRepository grants;
    private final TemporaryRoleService temporaryRoles;

    @Scheduled(cron = "0 0 9-20 * * *", zone = "Asia/Kolkata")
    public void run() {
        LocalDateTime now = LocalDateTime.now();
        each(grants.findRunOut(now), temporaryRoles::closeRunOut);
        each(grants.findToRemind(now, now.plusDays(TemporaryRoleService.REMINDER_DAYS)), temporaryRoles::remind);
    }

    private static void each(List<Long> ids, Consumer<Long> action) {
        for (Long id : ids) {
            try {
                action.accept(id);
            } catch (RuntimeException e) {
                log.warn("Temporary role {} is left for the next run: {}", id, e.getMessage());
            }
        }
    }
}
