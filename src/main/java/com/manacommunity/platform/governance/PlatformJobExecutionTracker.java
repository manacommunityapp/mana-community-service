package com.manacommunity.platform.governance;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Records real scheduled job execution history in {@code manacommunity.platform_job_execution}
 * and maintains an explicit registry of idempotent jobs eligible for manual retry.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlatformJobExecutionTracker {

    private final JdbcTemplate jdbc;
    private final Map<String, RegisteredJob> retryRegistry = new ConcurrentHashMap<>();

    public record RegisteredJob(String jobName, String cronExpression, boolean idempotent, Runnable task) {}

    public void registerIdempotentJob(String jobName, String cronExpression, Runnable task) {
        retryRegistry.put(jobName, new RegisteredJob(jobName, cronExpression, true, task));
    }

    public RegisteredJob getRegisteredJob(String jobName) {
        return retryRegistry.get(jobName);
    }

    public boolean recordRun(String jobName, String cronExpression, boolean idempotent,
                             String triggeredBy, Runnable task) {
        Instant started = Instant.now();
        String status = "SUCCESS";
        String error = null;
        try {
            task.run();
        } catch (Throwable ex) {
            status = "FAILED";
            error = ex.getClass().getSimpleName() + ": " + (ex.getMessage() != null ? ex.getMessage() : "");
            log.warn("Tracked job {} failed: {}", jobName, error);
        }
        Instant finished = Instant.now();
        long durationMs = Math.max(0L, finished.toEpochMilli() - started.toEpochMilli());
        persistExecution(jobName, cronExpression, status, durationMs, idempotent, triggeredBy, error, started, finished);
        return "SUCCESS".equals(status);
    }

    private void persistExecution(String jobName, String cronExpression, String status,
                                  long durationMs, boolean idempotent, String triggeredBy,
                                  String errorMessage, Instant startedAt, Instant finishedAt) {
        try {
            jdbc.update(
                    """
                    INSERT INTO manacommunity.platform_job_execution
                      (job_name, cron_expression, status, duration_ms, idempotent, triggered_by, error_message, started_at, finished_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    jobName, cronExpression, status, durationMs, idempotent,
                    triggeredBy != null ? triggeredBy : "SCHEDULER",
                    errorMessage, Timestamp.from(startedAt), Timestamp.from(finishedAt)
            );
        } catch (Exception e) {
            log.debug("platform_job_execution table unavailable: {}", e.getMessage());
        }
    }
}
