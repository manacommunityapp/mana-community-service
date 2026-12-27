package com.manacommunity.platform.governance;

import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.GitProperties;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.*;

/**
 * SUPER_ADMIN governance API powering job execution history, two-person approval
 * change requests, backup/restore verification logs, application runtime versions,
 * and payment operations summaries.
 *
 * <p>Every endpoint reports {@code available: false} honestly if its backing table has
 * not yet been migrated or is inaccessible — never fabricates healthy records.</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/platform/governance")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class PlatformGovernanceController {

    private final JdbcTemplate jdbc;
    private final Environment environment;
    private final Optional<GitProperties> gitProperties;

    @Autowired(required = false)
    private PlatformJobExecutionTracker jobTracker;

    @Value("${spring.application.name:mana-community-service}")
    private String appName;

    public record ListResponse<T>(boolean available, String message, List<T> items) {}

    public record ChangeRequestCreate(String requestType, String targetKey, String summary, String payloadJson) {}

    public record ChangeRequestReview(String decision, String reviewNote) {}

    @GetMapping("/jobs")
    public ResponseEntity<ListResponse<Map<String, Object>>> listJobExecutions() {
        return queryList(
                """
                SELECT id, job_name, cron_expression, status, duration_ms, idempotent,
                       triggered_by, error_message, started_at, finished_at
                FROM manacommunity.platform_job_execution
                ORDER BY started_at DESC
                LIMIT 50
                """,
                "Loaded from platform_job_execution",
                "platform_job_execution table unavailable (run Liquibase migration 202612270100)."
        );
    }

    @PostMapping("/jobs/{id}/retry")
    public ResponseEntity<Map<String, Object>> retryJobExecution(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        String actor = principal != null ? principal.getUsername() : "unknown-super-admin";
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT job_name, status, idempotent FROM manacommunity.platform_job_execution WHERE id = ?", id);
            if (rows.isEmpty()) {
                return ResponseEntity.notFound().build();
            }
            Map<String, Object> row = rows.get(0);
            String jobName = String.valueOf(row.get("job_name"));
            String status = String.valueOf(row.get("status"));
            boolean idempotent = Boolean.TRUE.equals(row.get("idempotent"));
            if (!isRetryAllowed(status, idempotent)) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                        "error", "Manual retry is only allowed for FAILED, idempotent jobs.",
                        "status", status,
                        "idempotent", idempotent
                ));
            }
            if (jobTracker == null || jobTracker.getRegisteredJob(jobName) == null) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                        "error", "No registered idempotent retry handler for job '" + jobName + "'."
                ));
            }
            PlatformJobExecutionTracker.RegisteredJob registered = jobTracker.getRegisteredJob(jobName);
            boolean succeeded = jobTracker.recordRun(jobName, registered.cronExpression(), true, "MANUAL_RETRY:" + actor, registered.task());
            recordPrivilegedAudit(actor, "JOB_MANUAL_RETRY", "JOB_EXECUTION", String.valueOf(id), jobName + " -> " + (succeeded ? "SUCCESS" : "FAILED"));
            return ResponseEntity.ok(Map.of("jobId", id, "jobName", jobName, "succeeded", succeeded));
        } catch (Exception e) {
            log.warn("Could not retry job {}: {}", id, e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "platform_job_execution table unavailable."));
        }
    }

    static boolean isRetryAllowed(String status, boolean idempotent) {
        return idempotent && "FAILED".equalsIgnoreCase(status);
    }

    @GetMapping("/change-requests")
    public ResponseEntity<ListResponse<Map<String, Object>>> listChangeRequests() {
        return queryList(
                """
                SELECT id, request_type, target_key, summary, status, requested_by,
                       requested_at, reviewed_by, reviewed_at, review_note
                FROM manacommunity.platform_change_request
                ORDER BY requested_at DESC
                LIMIT 50
                """,
                "Loaded from platform_change_request",
                "platform_change_request table unavailable (run Liquibase migration 202612270101)."
        );
    }

    @PostMapping("/change-requests")
    public ResponseEntity<Map<String, Object>> createChangeRequest(
            @RequestBody ChangeRequestCreate request,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (request.requestType() == null || request.requestType().isBlank()
                || request.targetKey() == null || request.targetKey().isBlank()
                || request.summary() == null || request.summary().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "requestType, targetKey, and summary are required."));
        }
        String actor = principal != null ? principal.getUsername() : "unknown-super-admin";
        try {
            Long id = jdbc.queryForObject(
                    """
                    INSERT INTO manacommunity.platform_change_request
                      (request_type, target_key, summary, payload_json, status, requested_by)
                    VALUES (?, ?, ?, ?, 'PENDING', ?)
                    RETURNING id
                    """,
                    Long.class,
                    request.requestType().trim().toUpperCase(Locale.ROOT),
                    request.targetKey().trim(),
                    request.summary().trim(),
                    request.payloadJson(),
                    actor
            );
            recordPrivilegedAudit(actor, "CHANGE_REQUEST_CREATED", "CHANGE_REQUEST", String.valueOf(id), request.summary());
            return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id, "status", "PENDING", "requestedBy", actor));
        } catch (Exception e) {
            log.warn("Could not create change request: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "platform_change_request table unavailable."));
        }
    }

    @PostMapping("/change-requests/{id}/review")
    public ResponseEntity<Map<String, Object>> reviewChangeRequest(
            @PathVariable Long id,
            @RequestBody ChangeRequestReview review,
            @AuthenticationPrincipal UserPrincipal principal) {
        String decision = review.decision() != null ? review.decision().trim().toUpperCase(Locale.ROOT) : "";
        if (!"APPROVED".equals(decision) && !"REJECTED".equals(decision)) {
            return ResponseEntity.badRequest().body(Map.of("error", "decision must be APPROVED or REJECTED."));
        }
        String reviewer = principal != null ? principal.getUsername() : "unknown-super-admin";
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT status, requested_by FROM manacommunity.platform_change_request WHERE id = ?", id);
            if (rows.isEmpty()) {
                return ResponseEntity.notFound().build();
            }
            String currentStatus = String.valueOf(rows.get(0).get("status"));
            String requestedBy = String.valueOf(rows.get(0).get("requested_by"));
            if (!"PENDING".equalsIgnoreCase(currentStatus)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("error", "Change request is already " + currentStatus + "."));
            }
            if (isSelfApproval(requestedBy, reviewer)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("error", "Two-person rule: requester cannot review their own change request."));
            }
            jdbc.update(
                    """
                    UPDATE manacommunity.platform_change_request
                    SET status = ?, reviewed_by = ?, reviewed_at = NOW(), review_note = ?
                    WHERE id = ?
                    """,
                    decision, reviewer, review.reviewNote(), id
            );
            recordPrivilegedAudit(reviewer, "CHANGE_REQUEST_" + decision, "CHANGE_REQUEST", String.valueOf(id), review.reviewNote());
            return ResponseEntity.ok(Map.of("id", id, "status", decision, "reviewedBy", reviewer));
        } catch (Exception e) {
            log.warn("Could not review change request {}: {}", id, e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "platform_change_request table unavailable."));
        }
    }

    static boolean isSelfApproval(String requestedBy, String reviewer) {
        return requestedBy != null && reviewer != null && requestedBy.equalsIgnoreCase(reviewer);
    }

    @GetMapping("/backups")
    public ResponseEntity<ListResponse<Map<String, Object>>> listBackups() {
        return queryList(
                """
                SELECT id, backup_type, target_name, status, size_bytes, storage_ref,
                       pitr_window_start, pitr_window_end, started_at, finished_at
                FROM manacommunity.platform_backup_history
                ORDER BY started_at DESC
                LIMIT 30
                """,
                "Loaded from platform_backup_history",
                "platform_backup_history table unavailable (run Liquibase migration 202612270102)."
        );
    }

    @GetMapping("/restore-tests")
    public ResponseEntity<ListResponse<Map<String, Object>>> listRestoreTests() {
        return queryList(
                """
                SELECT id, backup_id, environment, status, measured_rto_seconds,
                       measured_rpo_seconds, verified_by, notes, tested_at
                FROM manacommunity.platform_restore_test_history
                ORDER BY tested_at DESC
                LIMIT 30
                """,
                "Loaded from platform_restore_test_history",
                "platform_restore_test_history table unavailable (run Liquibase migration 202612270102)."
        );
    }

    @GetMapping("/applications")
    public ResponseEntity<Map<String, Object>> getApplicationRuntimeInfo() {
        long uptimeSeconds = ManagementFactory.getRuntimeMXBean().getUptime() / 1000;
        String version = gitProperties.map(g -> g.get("build.version")).orElse("unknown");
        String branch = gitProperties.map(GitProperties::getBranch).orElse("unknown");
        String commit = gitProperties.map(GitProperties::getShortCommitId).orElse("unknown");
        Map<String, Object> runtime = new LinkedHashMap<>();
        runtime.put("service", appName);
        runtime.put("version", version);
        runtime.put("branch", branch);
        runtime.put("commit", commit);
        runtime.put("javaVersion", System.getProperty("java.version", "unknown"));
        runtime.put("activeProfiles", environment.getActiveProfiles());
        runtime.put("uptimeSeconds", uptimeSeconds);
        runtime.put("capturedAt", Instant.now().toString());
        return ResponseEntity.ok(runtime);
    }

    @GetMapping("/payments/summary")
    public ResponseEntity<Map<String, Object>> getPaymentOpsSummary() {
        try {
            List<Map<String, Object>> byStatus = jdbc.queryForList(
                    """
                    SELECT status, COUNT(*) AS order_count, COALESCE(SUM(amount), 0) AS total_amount
                    FROM manacommunity.payment_order
                    WHERE created_at >= NOW() - INTERVAL '30 DAYS'
                    GROUP BY status
                    ORDER BY order_count DESC
                    """
            );
            List<Map<String, Object>> recentFailures = jdbc.queryForList(
                    """
                    SELECT id, reference_type, amount, status, created_at
                    FROM manacommunity.payment_order
                    WHERE status IN ('FAILED', 'PENDING', 'REFUND_PENDING')
                    ORDER BY created_at DESC
                    LIMIT 20
                    """
            );
            return ResponseEntity.ok(Map.of(
                    "available", true,
                    "capturedAt", Instant.now().toString(),
                    "byStatusLast30Days", byStatus,
                    "attentionOrders", recentFailures
            ));
        } catch (Exception e) {
            log.debug("Payment ops summary unavailable: {}", e.getMessage());
            return ResponseEntity.ok(Map.of(
                    "available", false,
                    "message", "payment_order telemetry unavailable: " + e.getMessage(),
                    "byStatusLast30Days", List.of(),
                    "attentionOrders", List.of()
            ));
        }
    }

    private ResponseEntity<ListResponse<Map<String, Object>>> queryList(
            String sql, String okMsg, String missingMsg) {
        try {
            return ResponseEntity.ok(new ListResponse<>(true, okMsg, jdbc.queryForList(sql)));
        } catch (Exception e) {
            log.debug("Governance table query failed: {}", e.getMessage());
            return ResponseEntity.ok(new ListResponse<>(false, missingMsg, List.of()));
        }
    }

    private void recordPrivilegedAudit(String actor, String action, String targetType, String targetId, String details) {
        try {
            jdbc.update(
                    """
                    INSERT INTO manacommunity.platform_privileged_action_audit
                      (actor, action, target_type, target_id, details_json)
                    VALUES (?, ?, ?, ?, ?)
                    """,
                    actor, action, targetType, targetId, details
            );
        } catch (Exception e) {
            log.debug("Privileged audit table unavailable: {}", e.getMessage());
        }
    }
}
