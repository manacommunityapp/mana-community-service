package com.manacommunity.api.hrm.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Appoints an HR_ADMIN for any existing HR organisation that does not have one
 * yet on startup, complementing V787 migration safely and idempotently.
 */
@Slf4j
@Component
@Order(200)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "mana.backfill.hr-admin.auto-run", havingValue = "true", matchIfMissing = true)
public class HrAdminBackfillRunner implements ApplicationRunner {

    private final HrAdminBackfillService backfillService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            int appointed = backfillService.appointMissingAdmins();
            if (appointed > 0) {
                log.info("[HRM] Backfilled HR_ADMIN for {} existing HR organisation(s) without an admin.", appointed);
            }
        } catch (Exception e) {
            log.warn("[HRM] Skipping HR_ADMIN backfill run on startup: {}", e.getMessage());
        }
    }
}
