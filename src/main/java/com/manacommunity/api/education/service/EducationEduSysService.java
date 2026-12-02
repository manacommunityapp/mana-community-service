package com.manacommunity.api.education.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.security.FieldEncryptionService;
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
    private static final int DEFAULT_EXPORT_PAGE_SIZE = 100;
    private static final int MAX_EXPORT_PAGE_SIZE = 500;
    private static final int MAX_ACK_PREVIEW = 50;
    private static final Set<String> VALID_AUTH_SCHEMES = Set.of("BEARER", "API_KEY_HEADER", "BASIC");

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final FieldEncryptionService fieldEncryption;

    @Transactional(readOnly = true)
    public Map<String, Object> getConnector(UserPrincipal actor, long institutionId) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);

        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, institution_id, community_id, tenant_code, base_url, api_key_masked,
                       webhook_secret_masked, api_key_secret_ref, auth_scheme, auth_header_name,
                       (api_key_enc IS NOT NULL OR api_key_secret_ref IS NOT NULL) AS has_outbound_credential,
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
            out.put("authScheme", "BEARER");
            out.put("authHeaderName", "Authorization");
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
        String authScheme = strOrDefault(body.get("authScheme"), "BEARER").toUpperCase(Locale.ROOT);
        if (!VALID_AUTH_SCHEMES.contains(authScheme)) {
            throw bad("authScheme must be BEARER, API_KEY_HEADER, or BASIC");
        }
        String defaultHeader = "API_KEY_HEADER".equals(authScheme) ? "X-EduSys-Api-Key" : HttpHeaders.AUTHORIZATION;
        String authHeaderName = strOrDefault(body.get("authHeaderName"), defaultHeader);
        String apiKeySecretRef = str(body.get("apiKeySecretRef"));
        if (apiKeySecretRef != null) {
            apiKeySecretRef = apiKeySecretRef.isBlank() ? null : apiKeySecretRef.trim();
        }

        String rawApiKey = str(body.get("apiKey"));
        String cleanApiKey = (rawApiKey != null && !rawApiKey.isBlank()) ? rawApiKey.trim() : null;
        String apiKeyEnc = cleanApiKey != null ? encryptSecret(cleanApiKey) : null;
        String maskedKey = cleanApiKey != null ? maskSecret(cleanApiKey) : null;
        String apiKeyHash = cleanApiKey != null ? sha256Hex(cleanApiKey) : null;

        String suppliedSecret = str(body.get("webhookSecret"));
        String rawWebhookSecret = (suppliedSecret != null && !suppliedSecret.isBlank())
                ? suppliedSecret.trim()
                : generateHexToken(24);

        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT id, api_key_hash, api_key_masked, api_key_enc, api_key_secret_ref, webhook_secret_enc, webhook_secret_masked, webhook_secret FROM manacommunity.education_edusys_connectors WHERE institution_id=? AND community_id=?",
                institutionId, communityId);

        if (existing.isEmpty()) {
            String encSecret = encryptSecret(rawWebhookSecret);
            String maskedWebhook = maskSecret(rawWebhookSecret);
            jdbc.update("""
                    INSERT INTO manacommunity.education_edusys_connectors
                    (institution_id, community_id, tenant_code, base_url, api_key_hash, api_key_masked,
                     api_key_enc, api_key_secret_ref, auth_scheme, auth_header_name,
                     webhook_secret, webhook_secret_enc, webhook_secret_masked, sync_mode, enabled_scopes, status, created_by)
                    VALUES (?,?,?,?,?,?,?,?,?,?,NULL,?,?,?,?,'CONFIGURED',?)
                    """, institutionId, communityId, tenantCode.trim(), baseUrl.trim(),
                    apiKeyHash, maskedKey, apiKeyEnc, apiKeySecretRef, authScheme, authHeaderName,
                    encSecret, maskedWebhook, syncMode, enabledScopes, userId);
        } else {
            Map<String, Object> cur = existing.get(0);
            String finalHash = apiKeyHash != null ? apiKeyHash : str(cur.get("api_key_hash"));
            String finalMasked = maskedKey != null ? maskedKey : str(cur.get("api_key_masked"));
            String finalApiKeyEnc = apiKeyEnc != null ? apiKeyEnc : str(cur.get("api_key_enc"));
            String finalSecretRef = body.containsKey("apiKeySecretRef") ? apiKeySecretRef : str(cur.get("api_key_secret_ref"));
            String finalEncWebhook;
            String finalWebhookMasked;
            if (suppliedSecret != null && !suppliedSecret.isBlank()) {
                String clean = suppliedSecret.trim();
                finalEncWebhook = encryptSecret(clean);
                finalWebhookMasked = maskSecret(clean);
            } else {
                String existingEnc = str(cur.get("webhook_secret_enc"));
                if (existingEnc != null && !existingEnc.isBlank()) {
                    finalEncWebhook = existingEnc;
                    finalWebhookMasked = strOrDefault(cur.get("webhook_secret_masked"), "***");
                } else {
                    String plain = decryptWebhookSecret(cur);
                    if (plain == null || plain.isBlank()) plain = rawWebhookSecret;
                    finalEncWebhook = encryptSecret(plain);
                    finalWebhookMasked = maskSecret(plain);
                }
            }
            jdbc.update("""
                    UPDATE manacommunity.education_edusys_connectors
                    SET tenant_code=?, base_url=?, api_key_hash=?, api_key_masked=?,
                        api_key_enc=?, api_key_secret_ref=?, auth_scheme=?, auth_header_name=?,
                        webhook_secret=NULL, webhook_secret_enc=?, webhook_secret_masked=?,
                        sync_mode=?, enabled_scopes=?, status='CONFIGURED', last_error=NULL, updated_at=NOW()
                    WHERE institution_id=? AND community_id=?
                    """, tenantCode.trim(), baseUrl.trim(), finalHash, finalMasked,
                    finalApiKeyEnc, finalSecretRef, authScheme, authHeaderName,
                    finalEncWebhook, finalWebhookMasked, syncMode, enabledScopes, institutionId, communityId);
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
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-EduSys-Tenant", Objects.toString(connector.get("tenant_code"), ""));
            applyOutboundAuthHeaders(headers, connector);
            try {
                RestTemplate rt = createRestTemplate();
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
            int pageSize = resolveExportPageSize(body);
            ExportExecutionResult exportResult = executePaginatedExport(
                    connectorId, institutionId, communityId, connector, entityScope, dryRun, pageSize);
            processed = exportResult.processed();
            succeeded = exportResult.succeeded();
            failed = exportResult.failed();
            errorMessage = exportResult.firstError();
            diffSummary.put("pageSize", pageSize);
            diffSummary.put("pagesProcessed", exportResult.pagesProcessed());
            diffSummary.putAll(exportResult.entityCounts());
            diffSummary.put("acknowledgementsSummary", exportResult.entityAckSummary());
            diffSummary.put("acknowledgements", limitPreview(exportResult.acknowledgements(), MAX_ACK_PREVIEW));
            diffSummary.put("failedRecords", limitPreview(exportResult.failedAcknowledgements(), MAX_ACK_PREVIEW));
            diffSummary.put("sampleStudents", limitPreview(exportResult.sampleStudents(), 5));
        } else {
            if (body == null || !(body.get("records") instanceof List<?> rawRecords) || rawRecords.isEmpty()) {
                throw bad("records array is required and cannot be empty for IMPORT_FROM_EDUSYS");
            }
            List<Map<String, Object>> incoming = new ArrayList<>(rawRecords.size());
            for (Object item : rawRecords) {
                if (!(item instanceof Map<?, ?> rawMap)) {
                    throw bad("Each import record must be an object with admissionNumber and givenName");
                }
                Map<String, Object> rec = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                    if (entry.getKey() != null) rec.put(String.valueOf(entry.getKey()), entry.getValue());
                }
                String admNoCheck = str(rec.get("admissionNumber"));
                String givenCheck = str(rec.get("givenName"));
                if (admNoCheck == null || admNoCheck.isBlank() || givenCheck == null || givenCheck.isBlank()) {
                    throw bad("Each import record must provide non-blank admissionNumber and givenName");
                }
                incoming.add(rec);
            }
            Long defaultBranchId = findPrimaryBranchId(institutionId, communityId);
            List<Map<String, Object>> preview = new ArrayList<>();

            for (Map<String, Object> rec : incoming) {
                processed++;
                String admNo = str(rec.get("admissionNumber")).trim();
                String extId = strOrDefault(rec.get("externalId"), admNo);
                String givenName = str(rec.get("givenName")).trim();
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
        String webhookSecret = decryptWebhookSecret(connector);
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw bad("Connector webhook secret is not configured");
        }
        String signature = hmacSha256Hex(raw, webhookSecret);
        return handleInboundWebhook(institutionId, signature, raw);
    }

    /** Verified HMAC-SHA256 external webhook receiver for EduSys push events. */
    @Transactional
    public Map<String, Object> handleInboundWebhook(long institutionId, String signatureHeader, String rawPayload) {
        List<Map<String, Object>> lookup = jdbc.queryForList(
                "SELECT connector_id, community_id, status, sync_mode FROM manacommunity.education_edusys_connector_lookup(?)",
                institutionId);
        if (lookup.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "EduSys connector not configured for institution");
        }
        Map<String, Object> conn = lookup.get(0);
        long connectorId = ((Number) conn.get("connector_id")).longValue();
        long communityId = ((Number) conn.get("community_id")).longValue();

        // Bind PostgreSQL tenant context before reading encrypted secret under RLS
        jdbc.queryForObject("SELECT set_config('app.current_community_id', ?, true)", String.class, String.valueOf(communityId));

        List<Map<String, Object>> secretRows = jdbc.queryForList(
                "SELECT webhook_secret_enc, webhook_secret FROM manacommunity.education_edusys_connectors WHERE id=? AND institution_id=? AND community_id=?",
                connectorId, institutionId, communityId);
        String secret = secretRows.isEmpty() ? null : decryptWebhookSecret(secretRows.get(0));

        if (signatureHeader == null || signatureHeader.isBlank() || secret == null || secret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing X-EduSys-Signature header");
        }
        String cleanSig = signatureHeader.trim().replaceFirst("^sha256=", "");
        String expectedSig = hmacSha256Hex(rawPayload == null ? "" : rawPayload, secret);
        if (!MessageDigest.isEqual(expectedSig.getBytes(StandardCharsets.UTF_8), cleanSig.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid EduSys webhook HMAC signature");
        }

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

    private record ExportSpec(String scope, String entityType, String payloadKey, String sql) {}

    private record ExportExecutionResult(
            int processed,
            int succeeded,
            int failed,
            int pagesProcessed,
            String firstError,
            Map<String, Object> entityCounts,
            Map<String, Object> entityAckSummary,
            List<Map<String, Object>> acknowledgements,
            List<Map<String, Object>> failedAcknowledgements,
            List<Map<String, Object>> sampleStudents
    ) {}

    private static int resolveExportPageSize(Map<String, Object> body) {
        if (body != null && body.get("pageSize") instanceof Number n) {
            return Math.max(1, Math.min(MAX_EXPORT_PAGE_SIZE, n.intValue()));
        }
        return DEFAULT_EXPORT_PAGE_SIZE;
    }

    private ExportExecutionResult executePaginatedExport(
            long connectorId,
            long institutionId,
            long communityId,
            Map<String, Object> connector,
            String entityScope,
            boolean dryRun,
            int pageSize
    ) {
        boolean all = "ALL".equals(entityScope);
        List<ExportSpec> specs = List.of(
                new ExportSpec("STUDENTS", "STUDENT", "students", """
                        SELECT id, student_code, admission_number, given_name, family_name, email, phone, status, branch_id, admission_date
                        FROM manacommunity.education_students
                        WHERE institution_id=? AND community_id=?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """),
                new ExportSpec("FEES", "FEE_INVOICE", "feeInvoices", """
                        SELECT id, student_id, academic_year_id, structure_id, gross_amount, discount_amount, net_amount, paid_amount, (net_amount - paid_amount) AS balance_amount, status, created_at
                        FROM manacommunity.education_fee_invoices
                        WHERE institution_id=? AND community_id=?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """),
                new ExportSpec("ATTENDANCE", "ATTENDANCE", "attendanceRecords", """
                        SELECT id, student_id, enrollment_id, section_id, academic_year_id, timetable_entry_id, attendance_date, status, note, recorded_at
                        FROM manacommunity.education_attendance_records
                        WHERE institution_id=? AND community_id=?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """),
                new ExportSpec("MARKS", "EXAM_MARK", "examMarks", """
                        SELECT id, examination_id, student_id, score, grade, remarks, graded_at
                        FROM manacommunity.education_exam_marks
                        WHERE institution_id=? AND community_id=?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """)
        );

        int totalProcessed = 0;
        int totalSucceeded = 0;
        int totalFailed = 0;
        int totalPages = 0;
        String firstError = null;
        Map<String, Object> entityCounts = new LinkedHashMap<>();
        Map<String, Object> entityAckSummary = new LinkedHashMap<>();
        List<Map<String, Object>> allAcks = new ArrayList<>();
        List<Map<String, Object>> failedAcks = new ArrayList<>();
        List<Map<String, Object>> sampleStudents = new ArrayList<>();

        for (ExportSpec spec : specs) {
            if (!all && !spec.scope().equals(entityScope)) {
                continue;
            }
            int offset = 0;
            int page = 0;
            int entityTotal = 0;
            int entitySucceeded = 0;
            int entityFailed = 0;

            while (true) {
                List<Map<String, Object>> rows = jdbc.queryForList(
                        spec.sql(), institutionId, communityId, pageSize, offset);
                if (rows.isEmpty()) {
                    break;
                }
                page++;
                totalPages++;
                entityTotal += rows.size();
                totalProcessed += rows.size();

                if ("STUDENTS".equals(spec.scope()) && sampleStudents.size() < 5) {
                    int remaining = 5 - sampleStudents.size();
                    sampleStudents.addAll(rows.subList(0, Math.min(remaining, rows.size())));
                }

                List<Map<String, Object>> batchAcks;
                if (dryRun || isSandbox(connector)) {
                    batchAcks = new ArrayList<>(rows.size());
                    for (Map<String, Object> row : rows) {
                        Long localId = longId(row.get("id"));
                        batchAcks.add(Map.of(
                                "entityType", spec.entityType(),
                                "localId", localId != null ? localId : 0L,
                                "page", page,
                                "status", "DRY_RUN_READY"
                        ));
                    }
                    entitySucceeded += rows.size();
                    totalSucceeded += rows.size();
                } else {
                    Map<String, Object> batchPayload = new LinkedHashMap<>();
                    batchPayload.put("institutionId", institutionId);
                    batchPayload.put("tenantCode", connector.get("tenant_code"));
                    batchPayload.put("entityType", spec.entityType());
                    batchPayload.put("page", page);
                    batchPayload.put("pageSize", pageSize);
                    batchPayload.put("exportedAt", Instant.now().toString());
                    batchPayload.put("records", rows);
                    batchPayload.put(spec.payloadKey(), rows);

                    BatchPushResult push = pushBatchAndCollectAcks(
                            connectorId, institutionId, communityId, connector, spec.entityType(), page, rows, batchPayload);
                    batchAcks = push.acks();
                    entitySucceeded += push.succeeded();
                    entityFailed += push.failed();
                    totalSucceeded += push.succeeded();
                    totalFailed += push.failed();
                    if (firstError == null && push.error() != null) {
                        firstError = push.error();
                    }
                    for (Map<String, Object> ack : batchAcks) {
                        if ("FAILED".equalsIgnoreCase(String.valueOf(ack.get("status"))) && failedAcks.size() < MAX_ACK_PREVIEW) {
                            failedAcks.add(ack);
                        }
                    }
                }

                for (Map<String, Object> ack : batchAcks) {
                    if (allAcks.size() < MAX_ACK_PREVIEW) {
                        allAcks.add(ack);
                    } else {
                        break;
                    }
                }

                offset += rows.size();
                if (rows.size() < pageSize) {
                    break;
                }
            }

            entityCounts.put(spec.payloadKey() + "Count", entityTotal);
            entityAckSummary.put(spec.entityType(), Map.of(
                    "processed", entityTotal,
                    "succeeded", entitySucceeded,
                    "failed", entityFailed,
                    "pages", page
            ));
        }

        return new ExportExecutionResult(
                totalProcessed,
                totalSucceeded,
                totalFailed,
                totalPages,
                firstError,
                entityCounts,
                entityAckSummary,
                allAcks,
                failedAcks,
                sampleStudents
        );
    }

    private record BatchPushResult(int succeeded, int failed, String error, List<Map<String, Object>> acks) {}

    @SuppressWarnings("unchecked")
    private BatchPushResult pushBatchAndCollectAcks(
            long connectorId,
            long institutionId,
            long communityId,
            Map<String, Object> connector,
            String entityType,
            int page,
            List<Map<String, Object>> rows,
            Map<String, Object> batchPayload
    ) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-EduSys-Tenant", Objects.toString(connector.get("tenant_code"), ""));
        applyOutboundAuthHeaders(headers, connector);

        try {
            RestTemplate rt = createRestTemplate();
            ResponseEntity<String> resp = rt.postForEntity(
                    URI.create(stripTrailingSlash(str(connector.get("base_url"))) + "/api/v1/sync"),
                    new HttpEntity<>(batchPayload, headers),
                    String.class);

            if (!resp.getStatusCode().is2xxSuccessful()) {
                String err = "Remote HTTP " + resp.getStatusCode().value();
                return failWholeBatch(entityType, page, rows, err);
            }

            Map<String, Object> parsedBody = parseJsonObject(resp.getBody());
            Object rawAckObj = parsedBody.get("acknowledgements");
            if (!(rawAckObj instanceof List<?>)) {
                rawAckObj = parsedBody.get("results");
            }

            if (rawAckObj instanceof List<?> rawAckList) {
                Map<Long, Map<String, Object>> ackByLocalId = new LinkedHashMap<>();
                for (Object item : rawAckList) {
                    if (!(item instanceof Map<?, ?> m)) continue;
                    Long localId = longId(m.get("localId"));
                    if (localId != null) {
                        Map<String, Object> normalized = new LinkedHashMap<>();
                        m.forEach((k, v) -> { if (k != null) normalized.put(String.valueOf(k), v); });
                        ackByLocalId.put(localId, normalized);
                    }
                }

                List<Map<String, Object>> acks = new ArrayList<>(rows.size());
                int ok = 0;
                int fail = 0;
                String firstErr = null;
                for (Map<String, Object> row : rows) {
                    Long localId = longId(row.get("id"));
                    Map<String, Object> remoteAck = localId != null ? ackByLocalId.get(localId) : null;
                    boolean ackOk = remoteAck != null && (
                            Boolean.TRUE.equals(remoteAck.get("success")) ||
                            Set.of("SUCCESS", "OK", "ACCEPTED").contains(
                                    strOrDefault(remoteAck.get("status"), "").toUpperCase(Locale.ROOT)));
                    String externalId = remoteAck != null ? str(remoteAck.get("externalId")) : null;
                    if (ackOk) {
                        if (localId != null && externalId != null && !externalId.isBlank()) {
                            upsertMapping(connectorId, institutionId, communityId, entityType, localId, externalId.trim());
                        }
                        ok++;
                        Map<String, Object> entry = new LinkedHashMap<>();
                        entry.put("entityType", entityType);
                        entry.put("localId", localId != null ? localId : 0L);
                        if (externalId != null) entry.put("externalId", externalId);
                        entry.put("page", page);
                        entry.put("status", "SUCCESS");
                        acks.add(entry);
                    } else {
                        String reason = remoteAck == null
                                ? "Missing per-record acknowledgement from EduSys"
                                : strOrDefault(remoteAck.get("error"), strOrDefault(remoteAck.get("message"), "Rejected by EduSys"));
                        if (firstErr == null) firstErr = truncate(reason, 490);
                        fail++;
                        acks.add(Map.of(
                                "entityType", entityType,
                                "localId", localId != null ? localId : 0L,
                                "page", page,
                                "status", "FAILED",
                                "error", truncate(reason, 200)
                        ));
                    }
                }
                return new BatchPushResult(ok, fail, firstErr, acks);
            }

            List<Map<String, Object>> acks = new ArrayList<>(rows.size());
            for (Map<String, Object> row : rows) {
                Long localId = longId(row.get("id"));
                acks.add(Map.of(
                        "entityType", entityType,
                        "localId", localId != null ? localId : 0L,
                        "page", page,
                        "status", "SUCCESS"
                ));
            }
            return new BatchPushResult(rows.size(), 0, null, acks);
        } catch (Exception ex) {
            return failWholeBatch(entityType, page, rows, truncate("Live push failed: " + ex.getMessage(), 490));
        }
    }

    private static BatchPushResult failWholeBatch(
            String entityType, int page, List<Map<String, Object>> rows, String err) {
        List<Map<String, Object>> acks = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Long localId = longId(row.get("id"));
            acks.add(Map.of(
                    "entityType", entityType,
                    "localId", localId != null ? localId : 0L,
                    "page", page,
                    "status", "FAILED",
                    "error", truncate(err, 200)
            ));
        }
        return new BatchPushResult(0, rows.size(), err, acks);
    }

    private static Long longId(Object val) {
        if (val instanceof Number n) return n.longValue();
        if (val == null) return null;
        try {
            return Long.parseLong(String.valueOf(val).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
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

    protected RestTemplate createRestTemplate() {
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

    private String encryptSecret(String rawSecret) {
        if (fieldEncryption == null) {
            throw new IllegalStateException("FieldEncryptionService must be configured to persist connector credentials encrypted");
        }
        return fieldEncryption.encrypt(rawSecret);
    }

    private String decryptWebhookSecret(Map<String, Object> connector) {
        String enc = str(connector.get("webhook_secret_enc"));
        if (enc != null && !enc.isBlank()) {
            return fieldEncryption != null ? fieldEncryption.decrypt(enc) : enc;
        }
        return str(connector.get("webhook_secret"));
    }

    private String resolveOutboundApiKey(Map<String, Object> connector) {
        String enc = str(connector.get("api_key_enc"));
        if (enc != null && !enc.isBlank()) {
            if (fieldEncryption == null) {
                throw new IllegalStateException("FieldEncryptionService is required to decrypt connector API key");
            }
            return fieldEncryption.decrypt(enc);
        }
        String secretRef = str(connector.get("api_key_secret_ref"));
        if (secretRef != null && secretRef.startsWith("env:")) {
            String envVal = System.getenv(secretRef.substring(4).trim());
            if (envVal != null && !envVal.isBlank()) {
                return envVal.trim();
            }
        }
        return null;
    }

    private void applyOutboundAuthHeaders(HttpHeaders headers, Map<String, Object> connector) {
        String apiKey = resolveOutboundApiKey(connector);
        if (apiKey == null || apiKey.isBlank()) {
            throw bad("Encrypted EduSys API key or secret reference is required for live outbound authentication");
        }
        String scheme = strOrDefault(connector.get("auth_scheme"), "BEARER").toUpperCase(Locale.ROOT);
        String defaultHeader = "API_KEY_HEADER".equals(scheme) ? "X-EduSys-Api-Key" : HttpHeaders.AUTHORIZATION;
        String headerName = strOrDefault(connector.get("auth_header_name"), defaultHeader);
        switch (scheme) {
            case "API_KEY_HEADER" -> headers.set(headerName, apiKey);
            case "BASIC" -> {
                String encoded = apiKey.startsWith("Basic ")
                        ? apiKey
                        : "Basic " + Base64.getEncoder().encodeToString(apiKey.getBytes(StandardCharsets.UTF_8));
                headers.set(headerName, encoded);
            }
            default -> headers.set(headerName, apiKey.startsWith("Bearer ") ? apiKey : "Bearer " + apiKey);
        }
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
