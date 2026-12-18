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

/** Daily notice to administrators about documents expiring within 30 days; same tenant handling as the other education schedulers. */
@Slf4j
@Component
@RequiredArgsConstructor
public class EducationDocumentExpiryScheduler {
    private final JdbcTemplate jdbc;
    private final EducationDocumentService documents;
    private final TransactionTemplate transactionTemplate;

    @Value("${app.education.scheduler.enabled:true}")
    private boolean schedulerEnabled = true;

    @Scheduled(cron = "${app.education.scheduler.document-expiry-cron:0 0 7 * * *}", zone = "Asia/Kolkata")
    public void notifyExpiringDocuments() {
        if (!schedulerEnabled) return;
        List<Map<String, Object>> tenants;
        try {
            tenants = jdbc.queryForList("SELECT * FROM manacommunity.education_verified_institution_tenants()");
        } catch (Exception ex) {
            log.debug("Skipping document expiry cycle (tenant helper unavailable): {}", ex.getMessage());
            return;
        }
        int total = 0;
        for (Map<String, Object> t : tenants) {
            long institutionId = ((Number) t.get("institution_id")).longValue();
            long communityId = ((Number) t.get("community_id")).longValue();
            try {
                Integer n = transactionTemplate.execute(status -> {
                    jdbc.queryForObject("SELECT set_config('app.current_community_id', ?, true)", String.class, String.valueOf(communityId));
                    return documents.notifyExpiring(institutionId, communityId);
                });
                if (n != null) total += n;
            } catch (Exception ex) {
                log.warn("Education document expiry notice failed for institution={} community={}: {}", institutionId, communityId, ex.getMessage());
            }
        }
        if (total > 0) log.info("Education document expiry notices queued for {} documents", total);
    }
}
