package com.manacommunity.api.education.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * Scheduled automation for Education ERP monthly recurring hostel/mess/transport billing
 * and daily overdue fee dunning notifications.
 *
 * Uses V630 SECURITY DEFINER helper {@code education_verified_institution_tenants()} to discover
 * verified institutions and sets PostgreSQL RLS tenant context per institution transaction.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EducationBillingScheduler {
    private final JdbcTemplate jdbc;
    private final EducationFinanceService financeService;
    private final TransactionTemplate transactionTemplate;

    @Value("${app.education.scheduler.enabled:true}")
    private boolean schedulerEnabled = true;

    /** Runs on the 1st of each month at 02:00 IST to issue recurring hostel/mess/transport invoices. */
    @Scheduled(cron = "${app.education.scheduler.recurring-cron:0 0 2 1 * *}", zone = "Asia/Kolkata")
    public void runMonthlyRecurringBilling() {
        if (!schedulerEnabled) return;
        String period = YearMonth.now().toString();
        LocalDate dueDate = LocalDate.now().plusDays(10);
        List<Map<String, Object>> tenants = loadVerifiedTenants();
        int totalGenerated = 0;
        for (Map<String, Object> t : tenants) {
            long institutionId = ((Number) t.get("institution_id")).longValue();
            long communityId = ((Number) t.get("community_id")).longValue();
            long actorUserId = ((Number) t.get("created_by")).longValue();
            try {
                Map<String, Object> result = transactionTemplate.execute(status -> {
                    jdbc.queryForObject("SELECT set_config('app.current_community_id', ?, true)", String.class, String.valueOf(communityId));
                    return financeService.generateRecurringBillingSystem(institutionId, communityId, actorUserId, period, dueDate, null);
                });
                if (result != null && result.get("generatedInvoices") instanceof Number n) {
                    totalGenerated += n.intValue();
                }
            } catch (Exception ex) {
                log.warn("Education monthly recurring billing failed for institution={} community={}: {}", institutionId, communityId, ex.getMessage());
            }
        }
        if (totalGenerated > 0) {
            log.info("Education monthly recurring billing period={} generated {} invoices across {} verified institutions",
                    period, totalGenerated, tenants.size());
        }
    }

    /** Runs daily at 08:30 IST to apply configured late-fee slabs and notify parents of overdue fee invoices. */
    @Scheduled(cron = "${app.education.scheduler.dunning-cron:0 30 8 * * *}", zone = "Asia/Kolkata")
    public void runDailyOverdueDunning() {
        if (!schedulerEnabled) return;
        List<Map<String, Object>> tenants = loadVerifiedTenants();
        int totalReminders = 0;
        for (Map<String, Object> t : tenants) {
            long institutionId = ((Number) t.get("institution_id")).longValue();
            long communityId = ((Number) t.get("community_id")).longValue();
            try {
                Map<String, Object> result = transactionTemplate.execute(status -> {
                    jdbc.queryForObject("SELECT set_config('app.current_community_id', ?, true)", String.class, String.valueOf(communityId));
                    return financeService.runDunningSystem(institutionId, communityId);
                });
                if (result != null && result.get("remindersQueued") instanceof Number n) {
                    totalReminders += n.intValue();
                }
            } catch (Exception ex) {
                log.warn("Education daily dunning failed for institution={} community={}: {}", institutionId, communityId, ex.getMessage());
            }
        }
        if (totalReminders > 0) {
            log.info("Education daily dunning queued {} reminders across {} verified institutions", totalReminders, tenants.size());
        }
    }

    private List<Map<String, Object>> loadVerifiedTenants() {
        try {
            return jdbc.queryForList("SELECT * FROM manacommunity.education_verified_institution_tenants()");
        } catch (Exception ex) {
            log.debug("Skipping education billing scheduler cycle (tenant helper unavailable): {}", ex.getMessage());
            return List.of();
        }
    }
}
