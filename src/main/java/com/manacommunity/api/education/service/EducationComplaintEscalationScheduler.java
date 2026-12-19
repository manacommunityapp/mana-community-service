package com.manacommunity.api.education.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

/**
 * Hourly escalation of complaints that passed their SLA. Follows the tenant handling used by
 * {@link EducationBillingScheduler}: discover verified institutions through the SECURITY DEFINER helper and set the
 * RLS community context per transaction.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EducationComplaintEscalationScheduler {
    private final JdbcTemplate jdbc;
    private final EducationComplaintService complaints;
    private final TransactionTemplate transactionTemplate;

    @Value("${app.education.scheduler.enabled:true}")
    private boolean schedulerEnabled = true;

    @Scheduled(cron = "${app.education.scheduler.complaint-escalation-cron:0 15 * * * *}", zone = "Asia/Kolkata")
    public void escalateOverdueComplaints() {
        if (!schedulerEnabled) return;
        List<Map<String, Object>> tenants;
        try {
            tenants = jdbc.queryForList("SELECT * FROM manacommunity.education_verified_institution_tenants()");
        } catch (Exception ex) {
            log.debug("Skipping complaint escalation cycle (tenant helper unavailable): {}", ex.getMessage());
            return;
        }
        int total = 0;
        for (Map<String, Object> t : tenants) {
            long institutionId = ((Number) t.get("institution_id")).longValue();
            long communityId = ((Number) t.get("community_id")).longValue();
            try {
                Integer n = transactionTemplate.execute(status -> {
                    jdbc.queryForObject("SELECT set_config('app.current_community_id', ?, true)", String.class, String.valueOf(communityId));
                    return complaints.escalateOverdue(institutionId, communityId);
                });
                if (n != null) total += n;
            } catch (Exception ex) {
                log.warn("Education complaint escalation failed for institution={} community={}: {}", institutionId, communityId, ex.getMessage());
            }
        }
        if (total > 0) log.info("Education complaint escalation flagged {} overdue complaints across {} institutions", total, tenants.size());
    }
}
