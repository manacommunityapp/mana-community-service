package com.manacommunity.api.education.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

/**
 * EDU-015: External EduSys Integration Proof of Concept.
 * Supports per-institution connector config, connection validation, dry-run diff preview,
 * bidirectional sync (Mana <-> EduSys student/attendance/fee/mark payloads), external ID mappings,
 * and HMAC-SHA256 signed inbound webhooks.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EducationEduSysService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> VALID_SCOPES = Set.of("STUDENTS", "ATTENDANCE", "FEES", "MARKS");
    private static final Set<String> ADMIN_ROLES = Set.of("OWNER", "ADMIN", "PRINCIPAL");

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    @Transactional(readOnly = true)
    public Map<String, Object> getConnector(UserPrincipal actor, long institutionId) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);

        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, institution_id, community_id, tenant_code, base_url, api_key_masked,
                       sync_mode, enabled_scopes, status, last_tested_at, last_synced_at,
                       last_error, created_at, updated_at
                FROM manacommunity.education_edusys_connectors
                WHERE institution_id = ? AND community_id = ?
                """, institutionId, communityId);

        Map<String, Object> out = new LinkedHashMap<>();
        if (rows.isEmpty()) {
            out.put("configured", false);
            out.put("institutionId", institutionId);
            out.put("tenantCode", "INST-" + institutionId);
            out.put("baseUrl", "sandbox://edusys.local");
            out.put("syncMode", "DRY_RUN");
            out.put("enabledScopes", "STUDENTS,ATTENDANCE,FEES,MARKS");
            out.put("status", "UNCONFIGURED");
            out.put("webhookPath", "/api/education/edusys/webhooks/" + institutionId);
        } else {
            out.put("configured", true);
            out.putAll(rows.get(0));
            out.put("webhookPath", "/api/education/edusys/webhooks/" + institutionId);
        }
        out.put("supportedEntities", List.of("STUDENTS", "ATTENDANCE", "FEES", "MARKS"));
        return out;
    }

    @Transactional
    public Map<String, Object> saveConnector(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long communityId = community(actor);
        long userId = user(actor);
        requireAdmin(actor, institutionId, communityId);

        String tenantCode = str(body.get("tenantCode"));
        if (tenantCode == null || tenantCode.isBlank()) tenantCode = "INST-" + institutionId;
        String baseUrl = str(body.get("baseUrl"));
        if (baseUrl == null || baseUrl.isBlank()) baseUrl = "sandbox://edusys.local";
        validateBaseUrl(baseUrl.trim());

        String syncMode = strOrDefault(body.get("syncMode"), "DRY_RUN").toUpperCase(Locale.ROOT);
        if (!Set.of("DRY_RUN", "LIVE").contains(syncMode)) {
            throw bad("syncMode must be DRY_RUN or LIVE");
        }

        String enabledScopes = normalizeScopes(strOrDefault(body.get("enabledScopes"), "STUDENTS,ATTENDANCE,FEES,MARKS"));
        String rawApiKey = str(body.get("apiKey"));
        String maskedKey = rawApiKey != null && !rawApiKey.isBlank() ? maskSecret(rawApiKey.trim()) : null;
        String apiKeyHash = rawApiKey != null && !rawApiKey.isBlank() ? sha256Hex(rawApiKey.trim()) : null;

        String suppliedSecret = str(body.get("webhookSecret"));
        String webhookSecret = (suppliedSecret != null && !suppliedSecret.isBlank())
                ? suppliedSecret.trim()
                : generateHexToken(24);

        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT id, api_key_hash, api_key_masked, webhook_secret FROM manacommunity.education_edusys_connectors WHERE institution_id=? AND community_id=?",
                institutionId, communityId);

        if (existing.isEmpty()) {
            jdbc.update("""
                    INSERT INTO manacommunity.education_edusys_connectors
                    (institution_id, community_id, tenant_code, base_url, api_key_hash, api_key_masked,
                     webhook_secret, sync_mode, enabled_scopes, status, created_by)
                    VALUES (?,?,?,?,?,?,?,?,?,'CONFIGURED',?)
                    """, institutionId, communityId, tenantCode.trim(), baseUrl.trim(),
                    apiKeyHash, maskedKey, webhookSecret, syncMode, enabledScopes, userId);
        } else {
            Map<String, Object> cur = existing.get(0);
            String finalHash = apiKeyHash != null ? apiKeyHash : str(cur.get("api_key_hash"));
            String finalMasked = maskedKey != null ? maskedKey : str(cur.get("api_key_masked"));
            String finalWebhook = (suppliedSecret != null && !suppliedSecret.isBlank())
                    ? suppliedSecret.trim()
                    : str(cur.get("webhook_secret"));
            jdbc.update("""
                    UPDATE manacommunity.education_edusys_connectors
                    SET tenant_code=?, base_url=?, api_key_hash=?, api_key_masked=?, webhook_secret=?,
                        sync_mode=?, enabled_scopes=?, status='CONFIGURED', last_error=NULL, updated_at=NOW()
                    WHERE institution_id=? AND community_id=?
                    """, tenantCode.trim(), baseUrl.trim(), finalHash, finalMasked, finalWebhook,
                    syncMode, enabledScopes, institutionId, communityId);
        }

        return getConnector(actor, institutionId);
    }

    @Transactional
    public Map<String, Object> testConnection(UserPrincipal actor, long institutionId) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);
        Map<String, Object> connector = requireConnector(institutionId, communityId);

        String baseUrl = str(connector.get("base_url"));
        String syncMode = strOrDefault(connector.get("sync_mode"), "DRY_RUN");
        long startedMs = System.currentTimeMillis();
        boolean connected;
        String detail;

        if ("DRY_RUN".equalsIgnoreCase(syncMode) || (baseUrl != null && baseUrl.startsWith("sandbox://"))) {
            connected = true;
            detail = "Sandbox / Dry-Run EduSys contract verified for tenant " + connector.get("tenant_code");
        } else {
            try {
                RestTemplate rt = buildRestTemplate();
                HttpHeaders headers = new HttpHeaders();
                headers.set("X-EduSys-Tenant", Objects.toString(connector.get("tenant_code"), ""));
                ResponseEntity<String> resp = rt.exchange(
                        URI.create(stripTrailingSlash(baseUrl) + "/health"),
                        HttpMethod.GET,
                        new HttpEntity<>(headers),
                        String.class);
                connected = resp.getStatusCode().is2xxSuccessful();
                detail = "HTTP " + resp.getStatusCode().value() + " from EduSys endpoint";
            } catch (Exception ex) {
                connected = false;
                detail = "Live connection failed: " + ex.getMessage();
            }
        }

        long latencyMs = Math.max(1L, System.currentTimeMillis() - startedMs);
        String newStatus = connected ? "CONNECTED" : "ERROR";
        jdbc.update("""
                UPDATE manacommunity.education_edusys_connectors
                SET status=?, last_tested_at=NOW(), last_error=?, updated_at=NOW()
                WHERE institution_id=? AND community_id=?
                """, newStatus, connected ? null : truncate(detail, 490), institutionId, communityId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("connected", connected);
        result.put("status", newStatus);
        result.put("syncMode", syncMode);
        result.put("baseUrl", baseUrl);
        result.put("latencyMs", latencyMs);
        result.put("detail", detail);
        return result;
    }

    @Transactional
    public Map<String, Object> runSync(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long communityId = community(actor);
        long userId = user(actor);
        requireAdmin(actor, institutionId, communityId);
        Map<String, Object> connector = requireConnector(institutionId, communityId);
        long connectorId = ((Number) connector.get("id")).longValue();

        String direction = strOrDefault(body != null ? body.get("direction") : null, "EXPORT_TO_EDUSYS").toUpperCase(Locale.ROOT);
        if (!Set.of("EXPORT_TO_EDUSYS", "IMPORT_FROM_EDUSYS").contains(direction)) {
            throw bad("direction must be EXPORT_TO_EDUSYS or IMPORT_FROM_EDUSYS");
        }
        String entityScope = strOrDefault(body != null ? body.get("entityScope") : null, "ALL").toUpperCase(Locale.ROOT);
        boolean dryRun = body != null && body.get("dryRun") != null
                ? Boolean.parseBoolean(String.valueOf(body.get("dryRun")))
                : !"LIVE".equalsIgnoreCase(str(connector.get("sync_mode")));

        int processed = 0;
        int succeeded = 0;
        int failed = 0;
        String errorMessage = null;
        Map<String, Object> diffSummary = new LinkedHashMap<>();
        diffSummary.put("direction", direction);
        diffSummary.put("entityScope", entityScope);
        diffSummary.put("dryRun", dryRun);
        diffSummary.put("tenantCode", connector.get("tenant_code"));

        if ("EXPORT_TO_EDUSYS".equals(direction)) {
            Map<String, Object> exportPayload = buildExportPayload(institutionId, communityId, entityScope);
            int studentCount = ((List<?>) exportPayload.get("students")).size();
            int feeCount = ((List<?>) exportPayload.get("feeInvoices")).size();
            int attendanceCount = ((Number) exportPayload.get("attendanceRecordsCount")).intValue();
            int marksCount = ((Number) exportPayload.get("examMarksCount")).intValue();
            processed = studentCount + feeCount + attendanceCount + marksCount;
            diffSummary.put("studentsCount", studentCount);
            diffSummary.put("feeInvoicesCount", feeCount);
            diffSummary.put("attendanceRecordsCount", attendanceCount);
            diffSummary.put("examMarksCount", marksCount);
            diffSummary.put("sampleStudents", limitPreview((List<?>) exportPayload.get("students"), 5));

            if (dryRun || isSandbox(connector)) {
                succeeded = processed;
            } else {
                try {
                    RestTemplate rt = buildRestTemplate();
                    HttpHeaders headers = new HttpHeaders();
                    headers.setContentType(MediaType.APPLICATION_JSON);
                    headers.set("X-EduSys-Tenant", Objects.toString(connector.get("tenant_code"), ""));
                    ResponseEntity<String> resp = rt.postForEntity(
                            URI.create(stripTrailingSlash(str(connector.get("base_url"))) + "/api/v1/sync"),
                            new HttpEntity<>(exportPayload, headers),
                            String.class);
                    if (resp.getStatusCode().is2xxSuccessful()) {
                        succeeded = processed;
                        diffSummary.put("remoteHttpStatus", resp.getStatusCode().value());
                    } else {
                        failed = processed;
                        errorMessage = "Remote HTTP " + resp.getStatusCode().value();
                    }
                } catch (Exception ex) {
                    failed = processed;
                    errorMessage = truncate("Live push failed: " + ex.getMessage(), 490);
                }
            }
        } else {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> incoming = body != null && body.get("records") instanceof List<?> list
                    ? (List<Map<String, Object>>) list
                    : defaultSampleImportRecords(institutionId);
            Long defaultBranchId = findPrimaryBranchId(institutionId, communityId);
            List<Map<String, Object>> preview = new ArrayList<>();

            for (Map<String, Object> rec : incoming) {
                processed++;
                String extId = strOrDefault(rec.get("externalId"), "EDUSYS-STU-" + processed);
                String admNo = strOrDefault(rec.get("admissionNumber"), "ES-" + extId);
                String givenName = strOrDefault(rec.get("givenName"), "Student");
                String familyName = str(rec.get("familyName"));

                boolean exists = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM manacommunity.education_students WHERE institution_id=? AND community_id=? AND admission_number=?",
                        Integer.class, institutionId, communityId, admNo) > 0;
                preview.add(Map.of("externalId", extId, "admissionNumber", admNo, "givenName", givenName, "action", exists ? "LINK" : "INSERT"));

                if (!dryRun) {
                    try {
                        Long localStudentId;
                        if (exists) {
                            localStudentId = jdbc.queryForObject(
                                    "SELECT id FROM manacommunity.education_students WHERE institution_id=? AND community_id=? AND admission_number=?",
                                    Long.class, institutionId, communityId, admNo);
                        } else {
                            if (defaultBranchId == null) {
                                throw bad("At least one institution branch is required before importing EduSys students");
                            }
                            localStudentId = jdbc.queryForObject("""
                                    INSERT INTO manacommunity.education_students
                                    (institution_id, community_id, branch_id, admission_number, given_name, family_name, email, phone, admission_date, status, created_by)
                                    VALUES (?,?,?,?,?,?,?,?,CURRENT_DATE,'ADMITTED',?) RETURNING id
                                    """, Long.class, institutionId, communityId, defaultBranchId, admNo, givenName,
                                    familyName, rec.get("email"), rec.get("phone"), userId);
                        }
                        upsertMapping(connectorId, institutionId, communityId, "STUDENT", localStudentId, extId);
                        succeeded++;
                    } catch (Exception ex) {
                        failed++;
                        if (errorMessage == null) errorMessage = truncate(ex.getMessage(), 490);
                    }
                } else {
                    succeeded++;
                }
            }
            diffSummary.put("importPreview", limitPreview(preview, 10));
        }

        String runStatus = dryRun ? "DRY_RUN_READY" : (failed == 0 ? "SUCCESS" : (succeeded > 0 ? "PARTIAL" : "FAILED"));
        Long runId = insertRun(connectorId, institutionId, communityId, direction, entityScope, dryRun, runStatus,
                processed, succeeded, failed, diffSummary, errorMessage, userId);

        if (!dryRun) {
            jdbc.update("""
                    UPDATE manacommunity.education_edusys_connectors
                    SET last_synced_at=NOW(), status=?, last_error=?, updated_at=NOW()
                    WHERE id=?
                    """, failed == 0 ? "CONNECTED" : "ERROR", errorMessage, connectorId);
        }

        return oneRun(runId, institutionId, communityId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> syncRuns(UserPrincipal actor, long institutionId) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);
        return jdbc.queryForList("""
                SELECT id, connector_id, institution_id, direction, entity_scope, dry_run, status,
                       records_processed, records_succeeded, records_failed, diff_summary::text AS diff_summary_json,
                       error_message, triggered_by, started_at, finished_at
                FROM manacommunity.education_edusys_sync_runs
                WHERE institution_id=? AND community_id=?
                ORDER BY started_at DESC, id DESC LIMIT 30
                """, institutionId, communityId);
    }

    @Transactional
    public Map<String, Object> simulateWebhook(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);
        Map<String, Object> connector = requireConnector(institutionId, communityId);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", strOrDefault(body != null ? body.get("eventType") : null, "EDUSYS_ATTENDANCE_PULSE"));
        payload.put("externalBatchId", "WH-" + Instant.now().toEpochMilli());
        payload.put("recordsCount", body != null && body.get("recordsCount") instanceof Number n ? n.intValue() : 3);
        String raw = writeJson(payload);
        String signature = hmacSha256Hex(raw, str(connector.get("webhook_secret")));
        return handleInboundWebhook(institutionId, signature, raw);
    }

    /** Verified HMAC-SHA256 external webhook receiver for EduSys push events. */
    @Transactional
    public Map<String, Object> handleInboundWebhook(long institutionId, String signatureHeader, String rawPayload) {
        List<Map<String, Object>> lookup = jdbc.queryForList(
                "SELECT * FROM manacommunity.education_edusys_connector_lookup(?)", institutionId);
        if (lookup.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "EduSys connector not configured for institution");
        }
        Map<String, Object> conn = lookup.get(0);
        long connectorId = ((Number) conn.get("connector_id")).longValue();
        long communityId = ((Number) conn.get("community_id")).longValue();
        String secret = str(conn.get("webhook_secret"));

        if (signatureHeader == null || signatureHeader.isBlank() || secret == null || secret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing X-EduSys-Signature header");
        }
        String cleanSig = signatureHeader.trim().replaceFirst("^sha256=", "");
        String expectedSig = hmacSha256Hex(rawPayload == null ? "" : rawPayload, secret);
        if (!MessageDigest.isEqual(expectedSig.getBytes(StandardCharsets.UTF_8), cleanSig.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid EduSys webhook HMAC signature");
        }

        // Bind PostgreSQL tenant context before writing into RLS-enforced audit table
        jdbc.queryForObject("SELECT set_config('app.current_community_id', ?, true)", String.class, String.valueOf(communityId));

        Map<String, Object> parsed = parseJsonObject(rawPayload);
        String eventType = strOrDefault(parsed.get("eventType"), "EDUSYS_WEBHOOK");
        int count = parsed.get("recordsCount") instanceof Number n ? Math.max(1, n.intValue()) : 1;

        Map<String, Object> diff = Map.of(
                "eventType", eventType,
                "externalBatchId", strOrDefault(parsed.get("externalBatchId"), "N/A"),
                "hmacVerified", true
        );
        Long runId = insertRun(connectorId, institutionId, communityId, "WEBHOOK_INGEST",
                truncate(eventType, 35), false, "SUCCESS", count, count, 0, diff, null, null);
        return oneRun(runId, institutionId, communityId);
    }

    private Map<String, Object> buildExportPayload(long institutionId, long communityId, String entityScope) {
        boolean all = "ALL".equals(entityScope);
        List<Map<String, Object>> students = (all || "STUDENTS".equals(entityScope))
                ? jdbc.queryForList("""
                    SELECT id, student_code, admission_number, given_name, family_name, status, branch_id
                    FROM manacommunity.education_students
                    WHERE institution_id=? AND community_id=?
                    ORDER BY id DESC LIMIT 50
                    """, institutionId, communityId)
                : List.of();
        List<Map<String, Object>> feeInvoices = (all || "FEES".equals(entityScope))
                ? jdbc.queryForList("""
                    SELECT id, student_id, net_amount, paid_amount, (net_amount - paid_amount) AS balance_amount, status
                    FROM manacommunity.education_fee_invoices
                    WHERE institution_id=? AND community_id=?
                    ORDER BY id DESC LIMIT 50
                    """, institutionId, communityId)
                : List.of();
        int attendanceCount = (all || "ATTENDANCE".equals(entityScope))
                ? nonNullInt(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM manacommunity.education_attendance_records WHERE institution_id=? AND community_id=?",
                    Integer.class, institutionId, communityId))
                : 0;
        int marksCount = (all || "MARKS".equals(entityScope))
                ? nonNullInt(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM manacommunity.education_exam_marks WHERE institution_id=? AND community_id=?",
                    Integer.class, institutionId, communityId))
                : 0;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("institutionId", institutionId);
        out.put("exportedAt", Instant.now().toString());
        out.put("students", students);
        out.put("feeInvoices", feeInvoices);
        out.put("attendanceRecordsCount", attendanceCount);
        out.put("examMarksCount", marksCount);
        return out;
    }

    private List<Map<String, Object>> defaultSampleImportRecords(long institutionId) {
        return List.of(
                Map.of("externalId", "ES-" + institutionId + "-101", "admissionNumber", "EDUSYS-" + institutionId + "-101",
                        "givenName", "Aarav", "familyName", "Nair"),
                Map.of("externalId", "ES-" + institutionId + "-102", "admissionNumber", "EDUSYS-" + institutionId + "-102",
                        "givenName", "Meera", "familyName", "Rao")
        );
    }

    private void upsertMapping(long connectorId, long institutionId, long communityId, String entityType, Long localId, String externalId) {
        jdbc.update("""
                INSERT INTO manacommunity.education_edusys_external_mappings
                (connector_id, institution_id, community_id, entity_type, local_id, external_id, last_synced_at)
                VALUES (?,?,?,?,?,?,NOW())
                ON CONFLICT (institution_id, entity_type, external_id)
                DO UPDATE SET local_id=EXCLUDED.local_id, last_synced_at=NOW()
                """, connectorId, institutionId, communityId, entityType, localId, externalId);
    }

    private Long insertRun(long connectorId, long institutionId, long communityId, String direction, String scope,
                           boolean dryRun, String status, int processed, int succeeded, int failed,
                           Map<String, Object> diffSummary, String errorMessage, Long triggeredBy) {
        return jdbc.queryForObject("""
                INSERT INTO manacommunity.education_edusys_sync_runs
                (connector_id, institution_id, community_id, direction, entity_scope, dry_run, status,
                 records_processed, records_succeeded, records_failed, diff_summary, error_message, triggered_by, finished_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?,NOW()) RETURNING id
                """, Long.class, connectorId, institutionId, communityId, direction, scope, dryRun, status,
                processed, succeeded, failed, writeJson(diffSummary), errorMessage, triggeredBy);
    }

    private Map<String, Object> oneRun(Long runId, long institutionId, long communityId) {
        return jdbc.queryForMap("""
                SELECT id, connector_id, institution_id, direction, entity_scope, dry_run, status,
                       records_processed, records_succeeded, records_failed, diff_summary::text AS diff_summary_json,
                       error_message, triggered_by, started_at, finished_at
                FROM manacommunity.education_edusys_sync_runs
                WHERE id=? AND institution_id=? AND community_id=?
                """, runId, institutionId, communityId);
    }

    private Map<String, Object> requireConnector(long institutionId, long communityId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM manacommunity.education_edusys_connectors WHERE institution_id=? AND community_id=?",
                institutionId, communityId);
        if (rows.isEmpty()) {
            throw bad("Configure EduSys connector first before testing or syncing");
        }
        return rows.get(0);
    }

    private Long findPrimaryBranchId(long institutionId, long communityId) {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM manacommunity.education_branches WHERE institution_id=? AND community_id=? ORDER BY id ASC LIMIT 1",
                Long.class, institutionId, communityId);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private void requireAdmin(UserPrincipal actor, long institutionId, long communityId) {
        if (actor != null && actor.getAuthorities() != null && actor.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()) || "SUPER_ADMIN".equals(a.getAuthority()))) {
            return;
        }
        String role;
        try {
            role = jdbc.queryForObject(
                    "SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",
                    String.class, institutionId, communityId, user(actor));
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Active institution membership is required");
        }
        if (role == null || !ADMIN_ROLES.contains(role.toUpperCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Institution administrator role is required");
        }
    }

    private long community(UserPrincipal actor) {
        if (actor == null || actor.getCommunityId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Community context is required");
        }
        return actor.getCommunityId();
    }

    private long user(UserPrincipal actor) {
        if (actor == null || actor.getId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user is required");
        }
        return actor.getId();
    }

    private static void validateBaseUrl(String baseUrl) {
        if (baseUrl.startsWith("sandbox://")) return;
        if (!(baseUrl.startsWith("https://") || baseUrl.startsWith("http://"))) {
            throw bad("baseUrl must start with https://, http://, or sandbox://");
        }
    }

    private static String normalizeScopes(String raw) {
        List<String> out = new ArrayList<>();
        for (String token : raw.split(",")) {
            String trimmed = token.trim().toUpperCase(Locale.ROOT);
            if (!trimmed.isEmpty() && VALID_SCOPES.contains(trimmed) && !out.contains(trimmed)) {
                out.add(trimmed);
            }
        }
        if (out.isEmpty()) throw bad("At least one valid scope (STUDENTS, ATTENDANCE, FEES, MARKS) is required");
        return String.join(",", out);
    }

    private static boolean isSandbox(Map<String, Object> connector) {
        String baseUrl = str(connector.get("base_url"));
        return baseUrl == null || baseUrl.startsWith("sandbox://");
    }

    private static RestTemplate buildRestTemplate() {
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(4000);
        rf.setReadTimeout(6000);
        return new RestTemplate(rf);
    }

    private static String stripTrailingSlash(String url) {
        return url != null && url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static List<?> limitPreview(List<?> list, int max) {
        return list.size() <= max ? list : list.subList(0, max);
    }

    private static String maskSecret(String secret) {
        if (secret.length() <= 4) return "****";
        return "****" + secret.substring(secret.length() - 4);
    }

    private static String generateHexToken(int bytes) {
        byte[] buf = new byte[bytes];
        RANDOM.nextBytes(buf);
        StringBuilder sb = new StringBuilder(bytes * 2);
        for (byte b : buf) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static String sha256Hex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String hmacSha256Hex(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] bytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 failure", e);
        }
    }

    private String writeJson(Object obj) {
        try {
            return mapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonObject(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return mapper.readValue(raw, Map.class);
        } catch (Exception e) {
            return Map.of("raw", raw);
        }
    }

    private static int nonNullInt(Integer v) { return v == null ? 0 : v; }
    private static String str(Object o) { return o == null ? null : String.valueOf(o); }
    private static String strOrDefault(Object o, String def) {
        String s = str(o);
        return (s == null || s.isBlank()) ? def : s.trim();
    }
    private static String truncate(String s, int max) { return s == null ? null : (s.length() <= max ? s : s.substring(0, max)); }
    private static ResponseStatusException bad(String msg) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg); }
}
