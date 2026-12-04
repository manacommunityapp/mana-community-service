package com.manacommunity.api.education.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.security.FieldEncryptionService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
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
@ConditionalOnProperty(name = "app.education.edusys.enabled", havingValue = "true", matchIfMissing = false)
public class EducationEduSysService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> VALID_SCOPES = Set.of("STUDENTS", "ATTENDANCE", "FEES", "MARKS");
    private static final Set<String> ADMIN_ROLES = Set.of("OWNER", "ADMIN", "PRINCIPAL");
    private static final int DEFAULT_EXPORT_PAGE_SIZE = 100;
    private static final int MAX_EXPORT_PAGE_SIZE = 500;
    private static final int MAX_ACK_PREVIEW = 50;
    private static final long WEBHOOK_REPLAY_WINDOW_SECONDS = 300L;
    private static final int MAX_EXPORT_RETRIES = 2;
    private static final String DEFAULT_HEALTH_PATH = "/health";
    private static final String DEFAULT_SYNC_PATH = "/api/v1/sync";
    private static final Set<String> VALID_AUTH_SCHEMES = Set.of("BEARER", "API_KEY_HEADER", "BASIC");

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final FieldEncryptionService fieldEncryption;

    @Value("${app.education.edusys.allowed-domains:edusys.io,edusys.com,edusys.in,edusys.example.edu}")
    private String allowedDomainsCsv = "edusys.io,edusys.com,edusys.in,edusys.example.edu";

    @Transactional(readOnly = true)
    public Map<String, Object> getConnector(UserPrincipal actor, long institutionId) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);

        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, institution_id, community_id, tenant_code, base_url, api_key_masked,
                       webhook_secret_masked, api_key_secret_ref, auth_scheme, auth_header_name,
                       (api_key_enc IS NOT NULL OR api_key_secret_ref IS NOT NULL) AS has_outbound_credential,
                       health_path, sync_path, endpoints_verified, endpoints_verified_at,
                       credential_expires_at, last_rotated_at, last_cursor,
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
            out.put("healthPath", DEFAULT_HEALTH_PATH);
            out.put("syncPath", DEFAULT_SYNC_PATH);
            out.put("endpointsVerified", false);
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
        out.put("endpointsNotice", "Confirm healthPath and syncPath against official vendor-provided EduSys API documentation before enabling LIVE mode.");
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
        String cleanBaseUrl = baseUrl.trim();

        String syncMode = strOrDefault(body.get("syncMode"), "DRY_RUN").toUpperCase(Locale.ROOT);
        if (!Set.of("DRY_RUN", "LIVE").contains(syncMode)) {
            throw bad("syncMode must be DRY_RUN or LIVE");
        }
        validateBaseUrlForMode(cleanBaseUrl, syncMode);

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

        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT id, base_url, api_key_hash, api_key_masked, api_key_enc, api_key_secret_ref, webhook_secret_enc, webhook_secret_masked, webhook_secret, health_path, sync_path, endpoints_verified, credential_expires_at FROM manacommunity.education_edusys_connectors WHERE institution_id=? AND community_id=?",
                institutionId, communityId);
        Map<String, Object> cur = existing.isEmpty() ? null : existing.get(0);

        String healthPath = validateEndpointPath(
                strOrDefault(body.get("healthPath"), cur != null ? strOrDefault(cur.get("health_path"), DEFAULT_HEALTH_PATH) : DEFAULT_HEALTH_PATH),
                "healthPath");
        String syncPath = validateEndpointPath(
                strOrDefault(body.get("syncPath"), cur != null ? strOrDefault(cur.get("sync_path"), DEFAULT_SYNC_PATH) : DEFAULT_SYNC_PATH),
                "syncPath");

        boolean endpointsChanged = cur != null && (
                !cleanBaseUrl.equals(str(cur.get("base_url"))) ||
                !healthPath.equals(strOrDefault(cur.get("health_path"), DEFAULT_HEALTH_PATH)) ||
                !syncPath.equals(strOrDefault(cur.get("sync_path"), DEFAULT_SYNC_PATH)));
        boolean endpointsVerified;
        if (body.containsKey("endpointsVerified") && body.get("endpointsVerified") != null) {
            endpointsVerified = parseBooleanFlag(body.get("endpointsVerified"));
        } else if (cur != null && !endpointsChanged) {
            endpointsVerified = Boolean.TRUE.equals(cur.get("endpoints_verified"));
        } else {
            endpointsVerified = false;
        }

        if ("LIVE".equals(syncMode) && !cleanBaseUrl.startsWith("sandbox://") && !endpointsVerified) {
            throw bad("Enabling LIVE mode requires endpointsVerified=true after confirming healthPath and syncPath against official vendor-provided EduSys API documentation");
        }

        java.sql.Timestamp credentialExpiresAt = null;
        if (body.containsKey("credentialExpiresAt")) {
            Object rawExp = body.get("credentialExpiresAt");
            credentialExpiresAt = (rawExp == null || String.valueOf(rawExp).isBlank())
                    ? null : parseSqlTimestamp(String.valueOf(rawExp), "credentialExpiresAt");
        } else if (cur != null && cur.get("credential_expires_at") instanceof java.sql.Timestamp ts) {
            credentialExpiresAt = ts;
        }

        String rawApiKey = str(body.get("apiKey"));
        String cleanApiKey = (rawApiKey != null && !rawApiKey.isBlank()) ? rawApiKey.trim() : null;
        String apiKeyEnc = cleanApiKey != null ? encryptSecret(cleanApiKey) : null;
        String maskedKey = cleanApiKey != null ? maskSecret(cleanApiKey) : null;
        String apiKeyHash = cleanApiKey != null ? sha256Hex(cleanApiKey) : null;

        String suppliedSecret = str(body.get("webhookSecret"));
        boolean rotatedCredentials = cleanApiKey != null || (suppliedSecret != null && !suppliedSecret.isBlank());
        String rawWebhookSecret = (suppliedSecret != null && !suppliedSecret.isBlank())
                ? suppliedSecret.trim()
                : generateHexToken(24);

        if (existing.isEmpty()) {
            String encSecret = encryptSecret(rawWebhookSecret);
            String maskedWebhook = maskSecret(rawWebhookSecret);
            jdbc.update("""
                    INSERT INTO manacommunity.education_edusys_connectors
                    (institution_id, community_id, tenant_code, base_url, api_key_hash, api_key_masked,
                     api_key_enc, api_key_secret_ref, auth_scheme, auth_header_name,
                     webhook_secret, webhook_secret_enc, webhook_secret_masked,
                     health_path, sync_path, endpoints_verified, endpoints_verified_at, endpoints_verified_by,
                     credential_expires_at, last_rotated_at,
                     sync_mode, enabled_scopes, status, created_by)
                    VALUES (?,?,?,?,?,?,?,?,?,?,NULL,?,?,?,?,?,?,?, ?, NOW(), ?, ?, 'CONFIGURED', ?)
                    """, institutionId, communityId, tenantCode.trim(), cleanBaseUrl,
                    apiKeyHash, maskedKey, apiKeyEnc, apiKeySecretRef, authScheme, authHeaderName,
                    encSecret, maskedWebhook,
                    healthPath, syncPath, endpointsVerified,
                    endpointsVerified ? new java.sql.Timestamp(System.currentTimeMillis()) : null,
                    endpointsVerified ? userId : null,
                    credentialExpiresAt,
                    syncMode, enabledScopes, userId);
        } else {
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
                        health_path=?, sync_path=?, endpoints_verified=?,
                        endpoints_verified_at=CASE WHEN ? THEN COALESCE(endpoints_verified_at, NOW()) ELSE NULL END,
                        endpoints_verified_by=CASE WHEN ? THEN COALESCE(endpoints_verified_by, ?) ELSE NULL END,
                        credential_expires_at=?,
                        last_rotated_at=CASE WHEN ? THEN NOW() ELSE last_rotated_at END,
                        sync_mode=?, enabled_scopes=?, status='CONFIGURED', last_error=NULL, updated_at=NOW()
                    WHERE institution_id=? AND community_id=?
                    """, tenantCode.trim(), cleanBaseUrl, finalHash, finalMasked,
                    finalApiKeyEnc, finalSecretRef, authScheme, authHeaderName,
                    finalEncWebhook, finalWebhookMasked,
                    healthPath, syncPath, endpointsVerified, endpointsVerified, endpointsVerified, userId,
                    credentialExpiresAt, rotatedCredentials,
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
        boolean simulated = "DRY_RUN".equalsIgnoreCase(syncMode) || isSandbox(connector);
        boolean connected = false;
        String newStatus;
        String detail;

        if (simulated) {
            newStatus = "SIMULATED";
            detail = "Simulation only — no external network request sent for tenant " + connector.get("tenant_code");
        } else {
            validateOutboundHttpsTarget(baseUrl);
            requireVerifiedEndpointsIfLive(connector);
            requireNonExpiredCredential(connector);
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-EduSys-Tenant", Objects.toString(connector.get("tenant_code"), ""));
            applyOutboundAuthHeaders(headers, connector);
            String healthPath = resolveEndpointPath(connector.get("health_path"), DEFAULT_HEALTH_PATH);
            try {
                RestTemplate rt = createRestTemplate();
                ResponseEntity<String> resp = rt.exchange(
                        resolveLiveCallUri(baseUrl, healthPath),
                        HttpMethod.GET,
                        new HttpEntity<>(headers),
                        String.class);
                connected = resp.getStatusCode().is2xxSuccessful();
                newStatus = connected ? "CONNECTED" : "FAILED";
                detail = (connected ? "Verified HTTP " : "Rejected HTTP ") + resp.getStatusCode().value() + " from EduSys endpoint " + healthPath;
            } catch (Exception ex) {
                connected = false;
                newStatus = "FAILED";
                detail = "Live connection failed: " + ex.getMessage();
            }
        }

        long latencyMs = Math.max(1L, System.currentTimeMillis() - startedMs);
        jdbc.update("""
                UPDATE manacommunity.education_edusys_connectors
                SET status=?, last_tested_at=NOW(), last_error=?, updated_at=NOW()
                WHERE institution_id=? AND community_id=?
                """, newStatus, (simulated || connected) ? null : truncate(detail, 490), institutionId, communityId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("connected", connected);
        result.put("simulated", simulated);
        result.put("status", newStatus);
        result.put("syncMode", syncMode);
        result.put("baseUrl", baseUrl);
        result.put("healthPath", resolveEndpointPath(connector.get("health_path"), DEFAULT_HEALTH_PATH));
        result.put("latencyMs", latencyMs);
        result.put("detail", detail);
        return result;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> deadLetters(UserPrincipal actor, long institutionId) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);
        return jdbc.queryForList("""
                SELECT id, connector_id, institution_id, sync_run_id, entity_type, local_id,
                       payload::text AS payload_json, error_message, retry_count, status,
                       resolution_note, resolved_by, created_at, resolved_at
                FROM manacommunity.education_edusys_dead_letters
                WHERE institution_id=? AND community_id=?
                ORDER BY created_at DESC, id DESC LIMIT 100
                """, institutionId, communityId);
    }

    @Transactional
    public Map<String, Object> resolveDeadLetter(UserPrincipal actor, long institutionId, long deadLetterId, Map<String, Object> body) {
        long communityId = community(actor);
        long userId = user(actor);
        requireAdmin(actor, institutionId, communityId);
        String nextStatus = strOrDefault(body != null ? body.get("status") : null, "RESOLVED").toUpperCase(Locale.ROOT);
        if (!Set.of("RESOLVED", "DISCARDED").contains(nextStatus)) {
            throw bad("Dead-letter resolution status must be RESOLVED or DISCARDED");
        }
        String note = truncate(strOrDefault(body != null ? body.get("note") : null, "Manually reconciled by administrator"), 490);
        int updated = jdbc.update("""
                UPDATE manacommunity.education_edusys_dead_letters
                SET status=?, resolution_note=?, resolved_by=?, resolved_at=NOW()
                WHERE id=? AND institution_id=? AND community_id=?
                """, nextStatus, note, userId, deadLetterId, institutionId, communityId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Dead-letter record not found");
        }
        return jdbc.queryForMap("""
                SELECT id, connector_id, institution_id, sync_run_id, entity_type, local_id,
                       error_message, retry_count, status, resolution_note, resolved_by, created_at, resolved_at
                FROM manacommunity.education_edusys_dead_letters
                WHERE id=? AND institution_id=? AND community_id=?
                """, deadLetterId, institutionId, communityId);
    }

    @Transactional
    public Map<String, Object> runSync(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long communityId = community(actor);
        long userId = user(actor);
        requireAdmin(actor, institutionId, communityId);
        Map<String, Object> connector = requireConnector(institutionId, communityId);
        long connectorId = ((Number) connector.get("id")).longValue();

        if ("PAUSED".equalsIgnoreCase(str(connector.get("status")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "EduSys connector is currently PAUSED; resume it before executing sync runs");
        }

        String direction = strOrDefault(body != null ? body.get("direction") : null, "EXPORT_TO_EDUSYS").toUpperCase(Locale.ROOT);
        if (!Set.of("EXPORT_TO_EDUSYS", "IMPORT_FROM_EDUSYS").contains(direction)) {
            throw bad("direction must be EXPORT_TO_EDUSYS or IMPORT_FROM_EDUSYS");
        }
        String entityScope = strOrDefault(body != null ? body.get("entityScope") : null, "ALL").toUpperCase(Locale.ROOT);
        if (!"ALL".equals(entityScope) && !VALID_SCOPES.contains(entityScope)) {
            throw bad("entityScope must be ALL, STUDENTS, ATTENDANCE, FEES, or MARKS");
        }
        Set<String> allowedScopes = parseEnabledScopes(connector);
        if (allowedScopes.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "No EduSys entity scopes are enabled for this institution connector");
        }
        if ("EXPORT_TO_EDUSYS".equals(direction)) {
            if (!"ALL".equals(entityScope) && !allowedScopes.contains(entityScope)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Entity scope " + entityScope + " is not enabled in connector enabledScopes (" + String.join(",", allowedScopes) + ")");
            }
        } else {
            String importTargetScope = "ALL".equals(entityScope) ? "STUDENTS" : entityScope;
            if (!allowedScopes.contains(importTargetScope)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Import entity scope " + importTargetScope + " is not enabled in connector enabledScopes (" + String.join(",", allowedScopes) + ")");
            }
            if (!"STUDENTS".equals(importTargetScope)) {
                throw bad("IMPORT_FROM_EDUSYS currently supports STUDENTS scope records");
            }
        }

        boolean dryRun = body != null && body.get("dryRun") != null
                ? Boolean.parseBoolean(String.valueOf(body.get("dryRun")))
                : !"LIVE".equalsIgnoreCase(str(connector.get("sync_mode")));

        int processed = 0;
        int succeeded = 0;
        int failed = 0;
        String errorMessage = null;
        List<DeadLetterCandidate> deadLetterCandidates = List.of();
        Map<String, Object> diffSummary = new LinkedHashMap<>();
        diffSummary.put("direction", direction);
        diffSummary.put("entityScope", entityScope);
        diffSummary.put("enabledScopes", new ArrayList<>(allowedScopes));
        diffSummary.put("dryRun", dryRun);
        diffSummary.put("tenantCode", connector.get("tenant_code"));
        String nextCursor = null;

        if ("EXPORT_TO_EDUSYS".equals(direction)) {
            if (!dryRun && !isSandbox(connector)) {
                validateOutboundHttpsTarget(str(connector.get("base_url")));
                requireVerifiedEndpointsIfLive(connector);
                requireNonExpiredCredential(connector);
            }
            java.sql.Timestamp incrementalSince = resolveIncrementalSince(body, connector);
            if (incrementalSince != null) {
                diffSummary.put("incrementalSince", incrementalSince.toInstant().toString());
            }
            int pageSize = resolveExportPageSize(body);
            ExportExecutionResult exportResult = executePaginatedExport(
                    connectorId, institutionId, communityId, connector, entityScope, allowedScopes, dryRun, pageSize, incrementalSince);
            processed = exportResult.processed();
            succeeded = exportResult.succeeded();
            failed = exportResult.failed();
            errorMessage = exportResult.firstError();
            deadLetterCandidates = exportResult.deadLetters();
            nextCursor = "CURSOR-" + Instant.now().toString();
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
            if (failed > 0 || dryRun) {
                diffSummary.put("retryRecords", limitPreview(incoming, 50));
            }
        }

        boolean simulatedRun = dryRun || ("EXPORT_TO_EDUSYS".equals(direction) && isSandbox(connector));
        String runStatus = simulatedRun
                ? "SIMULATED"
                : (failed == 0 ? "SYNCED" : (succeeded > 0 ? "PARTIAL" : "FAILED"));
        Long runId = insertRun(connectorId, institutionId, communityId, direction, entityScope, dryRun, runStatus,
                processed, succeeded, failed, diffSummary, errorMessage, userId);

        if (!deadLetterCandidates.isEmpty()) {
            persistDeadLetters(connectorId, institutionId, communityId, runId, deadLetterCandidates);
        }

        if (!dryRun) {
            String connectorStatus = simulatedRun ? "SIMULATED" : (failed == 0 ? "SYNCED" : "FAILED");
            jdbc.update("""
                    UPDATE manacommunity.education_edusys_connectors
                    SET last_synced_at=NOW(), last_cursor=COALESCE(?, last_cursor), status=?, last_error=?, updated_at=NOW()
                    WHERE id=?
                    """, nextCursor, connectorStatus, errorMessage, connectorId);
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
    public Map<String, Object> pauseConnector(UserPrincipal actor, long institutionId) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);
        requireConnector(institutionId, communityId);
        jdbc.update("""
                UPDATE manacommunity.education_edusys_connectors
                SET status='PAUSED', updated_at=NOW()
                WHERE institution_id=? AND community_id=?
                """, institutionId, communityId);
        return getConnector(actor, institutionId);
    }

    @Transactional
    public Map<String, Object> resumeConnector(UserPrincipal actor, long institutionId) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);
        requireConnector(institutionId, communityId);
        jdbc.update("""
                UPDATE manacommunity.education_edusys_connectors
                SET status='CONFIGURED', last_error=NULL, updated_at=NOW()
                WHERE institution_id=? AND community_id=?
                """, institutionId, communityId);
        return getConnector(actor, institutionId);
    }

    @Transactional
    public Map<String, Object> pauseSync(UserPrincipal actor, long institutionId) {
        return pauseConnector(actor, institutionId);
    }

    @Transactional
    public Map<String, Object> resumeSync(UserPrincipal actor, long institutionId) {
        return resumeConnector(actor, institutionId);
    }

    @Transactional
    public Map<String, Object> retrySyncRun(UserPrincipal actor, long institutionId, long runId, Map<String, Object> overrideBody) {
        long communityId = community(actor);
        requireAdmin(actor, institutionId, communityId);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, direction, entity_scope, dry_run, diff_summary::text AS diff_summary_json
                FROM manacommunity.education_edusys_sync_runs
                WHERE id=? AND institution_id=? AND community_id=?
                """, runId, institutionId, communityId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "EduSys sync run not found");
        }
        Map<String, Object> prev = rows.get(0);
        String direction = strOrDefault(prev.get("direction"), "");
        if ("WEBHOOK_INGEST".equalsIgnoreCase(direction)) {
            throw bad("Inbound webhook runs cannot be manually retried via outbound sync");
        }
        Map<String, Object> retryPayload = new LinkedHashMap<>();
        retryPayload.put("direction", direction);
        retryPayload.put("entityScope", strOrDefault(prev.get("entity_scope"), "ALL"));
        boolean dryRun = overrideBody != null && overrideBody.get("dryRun") != null
                ? Boolean.parseBoolean(String.valueOf(overrideBody.get("dryRun")))
                : Boolean.TRUE.equals(prev.get("dry_run"));
        retryPayload.put("dryRun", dryRun);
        retryPayload.put("retriedFromRunId", runId);
        if ("IMPORT_FROM_EDUSYS".equalsIgnoreCase(direction)) {
            Object overrideRecords = overrideBody != null ? overrideBody.get("records") : null;
            if (overrideRecords instanceof List<?> list && !list.isEmpty()) {
                retryPayload.put("records", list);
            } else {
                Map<String, Object> diffMap = parseJsonObject(str(prev.get("diff_summary_json")));
                Object stored = diffMap.get("retryRecords");
                if (stored instanceof List<?> list && !list.isEmpty()) {
                    retryPayload.put("records", list);
                } else {
                    throw bad("Original import records were not retained for this run; provide records array to retry");
                }
            }
        }
        return runSync(actor, institutionId, retryPayload);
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
        return processInboundWebhook(institutionId, signature, null, null, raw, true);
    }

    /** Verified HMAC-SHA256 external webhook receiver for EduSys push events. */
    @Transactional
    public Map<String, Object> handleInboundWebhook(long institutionId, String signatureHeader, String rawPayload) {
        return processInboundWebhook(institutionId, signatureHeader, null, null, rawPayload, false);
    }

    /** Verified HMAC-SHA256 external webhook receiver with replay-window timestamp and event-ID deduplication. */
    @Transactional
    public Map<String, Object> handleInboundWebhook(
            long institutionId,
            String signatureHeader,
            String timestampHeader,
            String eventIdHeader,
            String rawPayload
    ) {
        return processInboundWebhook(institutionId, signatureHeader, timestampHeader, eventIdHeader, rawPayload, false);
    }

    private Map<String, Object> processInboundWebhook(
            long institutionId,
            String signatureHeader,
            String timestampHeader,
            String eventIdHeader,
            String rawPayload,
            boolean simulated
    ) {
        List<Map<String, Object>> lookup = jdbc.queryForList(
                "SELECT connector_id, community_id, status, sync_mode FROM manacommunity.education_edusys_connector_lookup(?)",
                institutionId);
        if (lookup.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "EduSys connector not configured for institution");
        }
        Map<String, Object> conn = lookup.get(0);
        if ("PAUSED".equalsIgnoreCase(str(conn.get("status")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "EduSys synchronization is currently PAUSED");
        }
        long connectorId = ((Number) conn.get("connector_id")).longValue();
        long communityId = ((Number) conn.get("community_id")).longValue();
        if ("PAUSED".equalsIgnoreCase(str(conn.get("status")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "EduSys connector is currently PAUSED; resume it before accepting webhooks");
        }

        // Bind PostgreSQL tenant context before reading encrypted secret under RLS
        jdbc.queryForObject("SELECT set_config('app.current_community_id', ?, true)", String.class, String.valueOf(communityId));

        List<Map<String, Object>> secretRows = jdbc.queryForList(
                "SELECT webhook_secret_enc, webhook_secret, created_by, enabled_scopes, status FROM manacommunity.education_edusys_connectors WHERE id=? AND institution_id=? AND community_id=?",
                connectorId, institutionId, communityId);
        Map<String, Object> connectorRow = secretRows.isEmpty() ? Map.of() : secretRows.get(0);
        if ("PAUSED".equalsIgnoreCase(str(connectorRow.get("status")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "EduSys connector is currently PAUSED; resume it before accepting webhooks");
        }
        String secret = secretRows.isEmpty() ? null : decryptWebhookSecret(connectorRow);
        Long connectorOwnerId = secretRows.isEmpty() ? null : longId(connectorRow.get("created_by"));

        if (signatureHeader == null || signatureHeader.isBlank() || secret == null || secret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing X-EduSys-Signature header");
        }
        String cleanTimestamp = timestampHeader != null && !timestampHeader.isBlank() ? timestampHeader.trim() : null;
        if (cleanTimestamp != null) {
            validateWebhookTimestampWindow(cleanTimestamp);
        }

        String safePayload = rawPayload == null ? "" : rawPayload;
        String cleanSig = signatureHeader.trim().replaceFirst("^sha256=", "");
        String expectedPayloadSig = hmacSha256Hex(safePayload, secret);
        boolean sigMatches = MessageDigest.isEqual(
                expectedPayloadSig.getBytes(StandardCharsets.UTF_8),
                cleanSig.getBytes(StandardCharsets.UTF_8));
        if (!sigMatches && cleanTimestamp != null) {
            String expectedTimestampedSig = hmacSha256Hex(cleanTimestamp + "." + safePayload, secret);
            sigMatches = MessageDigest.isEqual(
                    expectedTimestampedSig.getBytes(StandardCharsets.UTF_8),
                    cleanSig.getBytes(StandardCharsets.UTF_8));
        }
        if (!sigMatches) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid EduSys webhook HMAC signature");
        }

        Map<String, Object> parsed = parseJsonObjectStrict(rawPayload);
        if (cleanTimestamp == null && parsed.get("timestamp") != null) {
            validateWebhookTimestampWindow(String.valueOf(parsed.get("timestamp")));
        }

        String eventType = strOrDefault(parsed.get("eventType"), "").toUpperCase(Locale.ROOT);
        if (eventType.isBlank()) {
            throw bad("Webhook eventType is required");
        }

        String requiredScope = requiredScopeForWebhookEvent(eventType);
        Set<String> allowedScopes = parseEnabledScopes(connectorRow);
        if (!allowedScopes.contains(requiredScope)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Webhook event " + eventType + " requires scope " + requiredScope + " which is disabled for this connector");
        }

        String eventId = strOrDefault(eventIdHeader, str(parsed.get("eventId")));
        if (eventId != null && !eventId.isBlank()) {
            List<Long> duplicateEvents = jdbc.queryForList(
                    "SELECT id FROM manacommunity.education_edusys_webhook_events WHERE institution_id=? AND event_id=?",
                    Long.class, institutionId, eventId.trim());
            if (!duplicateEvents.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Duplicate EduSys webhook eventId already processed: " + eventId.trim());
            }
        }

        String externalBatchId = strOrDefault(parsed.get("externalBatchId"), "WH-" + Instant.now().toEpochMilli());
        Long actorUserId = resolveWebhookActorUserId(institutionId, communityId, connectorOwnerId);

        WebhookSyncOutcome outcome = processWebhookEvent(
                connectorId, institutionId, communityId, actorUserId, eventType, parsed);

        String runStatus = simulated ? "SIMULATED" : "SYNCED";
        Map<String, Object> diff = new LinkedHashMap<>();
        diff.put("eventType", eventType);
        diff.put("entityScope", outcome.entityScope());
        diff.put("externalBatchId", externalBatchId);
        if (eventId != null && !eventId.isBlank()) diff.put("eventId", eventId.trim());
        diff.put("hmacVerified", true);
        diff.put("simulated", simulated);
        diff.put("mode", outcome.mode());
        diff.put("syncedLocalIds", limitPreview(outcome.syncedLocalIds(), MAX_ACK_PREVIEW));

        jdbc.update("""
                UPDATE manacommunity.education_edusys_connectors
                SET last_synced_at=NOW(), status=?, last_error=NULL, updated_at=NOW()
                WHERE id=? AND institution_id=? AND community_id=?
                """, runStatus, connectorId, institutionId, communityId);

        Long runId = insertRun(connectorId, institutionId, communityId, "WEBHOOK_INGEST",
                outcome.entityScope(), simulated, runStatus, outcome.processed(), outcome.succeeded(), 0, diff, null, null);
        if (eventId != null && !eventId.isBlank()) {
            jdbc.update("""
                    INSERT INTO manacommunity.education_edusys_webhook_events
                    (connector_id, institution_id, community_id, event_id, event_type, payload_sha256, sync_run_id)
                    VALUES (?,?,?,?,?,?,?)
                    ON CONFLICT (institution_id, event_id) DO NOTHING
                    """, connectorId, institutionId, communityId, eventId.trim(), eventType, sha256Hex(safePayload), runId);
        }
        return oneRun(runId, institutionId, communityId);
    }

    private static String requiredScopeForWebhookEvent(String eventType) {
        return switch (eventType) {
            case "STUDENT_SYNC", "STUDENTS_SYNC", "STUDENT_UPSERT" -> "STUDENTS";
            case "ATTENDANCE_SYNC", "EDUSYS_ATTENDANCE_PULSE" -> "ATTENDANCE";
            case "FEE_PAYMENT_SYNC", "FEE_SYNC", "FEES_SYNC" -> "FEES";
            case "MARKS_SYNC", "EXAM_MARKS_SYNC" -> "MARKS";
            default -> throw bad("Unsupported EduSys webhook eventType: " + eventType);
        };
    }

    private record WebhookSyncOutcome(String entityScope, String mode, int processed, int succeeded, List<Long> syncedLocalIds) {}

    private WebhookSyncOutcome processWebhookEvent(
            long connectorId,
            long institutionId,
            long communityId,
            Long actorUserId,
            String eventType,
            Map<String, Object> payload
    ) {
        return switch (eventType) {
            case "STUDENT_SYNC", "STUDENTS_SYNC", "STUDENT_UPSERT" ->
                    ingestWebhookStudents(connectorId, institutionId, communityId, actorUserId, requireWebhookRecords(payload, eventType));
            case "ATTENDANCE_SYNC" ->
                    ingestWebhookAttendance(connectorId, institutionId, communityId, actorUserId, requireWebhookRecords(payload, eventType));
            case "EDUSYS_ATTENDANCE_PULSE" -> {
                if (payload.containsKey("records")) {
                    yield ingestWebhookAttendance(connectorId, institutionId, communityId, actorUserId, requireWebhookRecords(payload, eventType));
                }
                int count = payload.get("recordsCount") instanceof Number n ? Math.max(1, n.intValue()) : 1;
                yield new WebhookSyncOutcome("ATTENDANCE", "PULSE_HEARTBEAT", count, count, List.of());
            }
            case "FEE_PAYMENT_SYNC", "FEE_SYNC", "FEES_SYNC" ->
                    ingestWebhookFeePayments(connectorId, institutionId, communityId, actorUserId, requireWebhookRecords(payload, eventType));
            case "MARKS_SYNC", "EXAM_MARKS_SYNC" ->
                    ingestWebhookExamMarks(connectorId, institutionId, communityId, actorUserId, requireWebhookRecords(payload, eventType));
            default -> throw bad("Unsupported EduSys webhook eventType: " + eventType);
        };
    }

    private static List<Map<String, Object>> requireWebhookRecords(Map<String, Object> payload, String eventType) {
        if (!(payload.get("records") instanceof List<?> rawList) || rawList.isEmpty()) {
            throw bad("Non-empty records array is required for webhook eventType " + eventType);
        }
        List<Map<String, Object>> normalized = new ArrayList<>(rawList.size());
        for (Object item : rawList) {
            if (!(item instanceof Map<?, ?> rawMap)) {
                throw bad("Each webhook record for " + eventType + " must be a JSON object");
            }
            Map<String, Object> row = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                if (entry.getKey() != null) row.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            normalized.add(row);
        }
        return normalized;
    }

    private WebhookSyncOutcome ingestWebhookStudents(
            long connectorId,
            long institutionId,
            long communityId,
            Long actorUserId,
            List<Map<String, Object>> records
    ) {
        Long defaultBranchId = null;
        List<Long> localIds = new ArrayList<>(records.size());
        for (Map<String, Object> rec : records) {
            String admNo = str(rec.get("admissionNumber"));
            String givenName = str(rec.get("givenName"));
            String extId = strOrDefault(rec.get("externalId"), admNo);
            if (admNo == null || admNo.isBlank() || givenName == null || givenName.isBlank()) {
                throw bad("STUDENT webhook records require admissionNumber and givenName");
            }
            String cleanAdm = admNo.trim();
            String cleanGiven = givenName.trim();
            Long localStudentId = resolveMappedLocalId(institutionId, "STUDENT", extId);
            if (localStudentId == null) {
                List<Long> byAdm = jdbc.queryForList(
                        "SELECT id FROM manacommunity.education_students WHERE institution_id=? AND community_id=? AND admission_number=?",
                        Long.class, institutionId, communityId, cleanAdm);
                localStudentId = byAdm.isEmpty() ? null : byAdm.get(0);
            }
            if (localStudentId != null) {
                jdbc.update("""
                        UPDATE manacommunity.education_students
                        SET given_name=?, family_name=COALESCE(?, family_name), email=COALESCE(?, email),
                            phone=COALESCE(?, phone), updated_at=NOW(), profile_updated_at=NOW()
                        WHERE id=? AND institution_id=? AND community_id=?
                        """, cleanGiven, str(rec.get("familyName")), str(rec.get("email")),
                        str(rec.get("phone")), localStudentId, institutionId, communityId);
            } else {
                if (defaultBranchId == null) defaultBranchId = findPrimaryBranchId(institutionId, communityId);
                if (defaultBranchId == null) {
                    throw bad("At least one institution branch is required before inserting webhook students");
                }
                localStudentId = jdbc.queryForObject("""
                        INSERT INTO manacommunity.education_students
                        (institution_id, community_id, branch_id, admission_number, given_name, family_name, email, phone, admission_date, status, created_by)
                        VALUES (?,?,?,?,?,?,?,?,CURRENT_DATE,'ADMITTED',?) RETURNING id
                        """, Long.class, institutionId, communityId, defaultBranchId, cleanAdm, cleanGiven,
                        str(rec.get("familyName")), str(rec.get("email")), str(rec.get("phone")), actorUserId);
            }
            if (extId != null && !extId.isBlank()) {
                upsertMapping(connectorId, institutionId, communityId, "STUDENT", localStudentId, extId);
            }
            localIds.add(localStudentId);
        }
        return new WebhookSyncOutcome("STUDENTS", "RECORD_SYNC", records.size(), localIds.size(), localIds);
    }

    private WebhookSyncOutcome ingestWebhookAttendance(
            long connectorId,
            long institutionId,
            long communityId,
            Long actorUserId,
            List<Map<String, Object>> records
    ) {
        List<Long> localIds = new ArrayList<>(records.size());
        for (Map<String, Object> rec : records) {
            long studentId = resolveWebhookStudentId(institutionId, communityId, rec);
            String dateStr = str(rec.get("attendanceDate"));
            String status = str(rec.get("status"));
            if (dateStr == null || dateStr.isBlank() || status == null || status.isBlank()) {
                throw bad("ATTENDANCE webhook records require attendanceDate and status");
            }
            java.sql.Date attDate;
            try {
                attDate = java.sql.Date.valueOf(java.time.LocalDate.parse(dateStr.trim()));
            } catch (Exception ex) {
                throw bad("Invalid attendanceDate (expected YYYY-MM-DD): " + dateStr);
            }
            String normStatus = status.trim().toUpperCase(Locale.ROOT);
            if (!Set.of("PRESENT", "ABSENT", "LATE", "EXCUSED").contains(normStatus)) {
                throw bad("Invalid attendance status: " + status);
            }
            List<Map<String, Object>> enrollments = jdbc.queryForList("""
                    SELECT id, section_id, academic_year_id
                    FROM manacommunity.education_student_enrollments
                    WHERE institution_id=? AND community_id=? AND student_id=? AND status='ACTIVE'
                    ORDER BY id DESC LIMIT 1
                    """, institutionId, communityId, studentId);
            if (enrollments.isEmpty()) {
                throw bad("No active enrollment found for studentId " + studentId);
            }
            Map<String, Object> enr = enrollments.get(0);
            Long attId = jdbc.queryForObject("""
                    INSERT INTO manacommunity.education_attendance_records
                    (institution_id, community_id, student_id, enrollment_id, section_id, academic_year_id, attendance_date, status, note, recorded_by)
                    VALUES (?,?,?,?,?,?,?,?,?,?)
                    ON CONFLICT (student_id, attendance_date) WHERE timetable_entry_id IS NULL
                    DO UPDATE SET enrollment_id=EXCLUDED.enrollment_id, status=EXCLUDED.status, note=EXCLUDED.note,
                                  recorded_by=EXCLUDED.recorded_by, recorded_at=NOW()
                    RETURNING id
                    """, Long.class, institutionId, communityId, studentId,
                    enr.get("id"), enr.get("section_id"), enr.get("academic_year_id"),
                    attDate, normStatus, strOrDefault(rec.get("note"), "EduSys webhook sync"), actorUserId);
            String extId = str(rec.get("externalId"));
            if (extId != null && !extId.isBlank()) {
                upsertMapping(connectorId, institutionId, communityId, "ATTENDANCE", attId, extId.trim());
            }
            localIds.add(attId);
        }
        return new WebhookSyncOutcome("ATTENDANCE", "RECORD_SYNC", records.size(), localIds.size(), localIds);
    }

    private WebhookSyncOutcome ingestWebhookFeePayments(
            long connectorId,
            long institutionId,
            long communityId,
            Long actorUserId,
            List<Map<String, Object>> records
    ) {
        List<Long> localIds = new ArrayList<>(records.size());
        for (Map<String, Object> rec : records) {
            Long feeInvoiceId = longId(rec.get("feeInvoiceId"));
            String extInvoiceId = str(rec.get("externalInvoiceId"));
            String extId = strOrDefault(rec.get("externalId"), extInvoiceId);
            if (feeInvoiceId == null && extInvoiceId != null && !extInvoiceId.isBlank()) {
                feeInvoiceId = resolveMappedLocalId(institutionId, "FEE_INVOICE", extInvoiceId.trim());
            }
            if (feeInvoiceId == null) {
                throw bad("FEE webhook records require feeInvoiceId or mapped externalInvoiceId");
            }
            String reference = str(rec.get("reference"));
            if (reference == null || reference.isBlank()) {
                throw bad("FEE webhook records require a payment reference");
            }
            String method = strOrDefault(rec.get("method"), "GATEWAY").toUpperCase(Locale.ROOT);
            if (!Set.of("CASH", "BANK_TRANSFER", "CHEQUE", "UPI", "GATEWAY").contains(method)) {
                throw bad("Invalid fee payment method: " + method);
            }
            BigDecimal amount;
            try {
                Object rawAmt = rec.get("amount");
                if (rawAmt == null) throw new IllegalArgumentException();
                amount = new BigDecimal(String.valueOf(rawAmt));
            } catch (Exception ex) {
                throw bad("FEE webhook records require a positive numeric amount");
            }
            if (amount.signum() <= 0) {
                throw bad("FEE webhook amount must be greater than zero");
            }

            List<Map<String, Object>> invoices = jdbc.queryForList(
                    "SELECT id, invoice_id, net_amount, paid_amount FROM manacommunity.education_fee_invoices WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",
                    feeInvoiceId, institutionId, communityId);
            if (invoices.isEmpty()) {
                throw bad("Fee invoice not found: " + feeInvoiceId);
            }

            List<Long> existingPay = jdbc.queryForList(
                    "SELECT id FROM manacommunity.education_fee_payments WHERE community_id=? AND method=? AND reference=?",
                    Long.class, communityId, method, reference.trim());
            if (!existingPay.isEmpty()) {
                // Idempotent webhook replay: do not double-credit invoice
                localIds.add(feeInvoiceId);
                continue;
            }

            Map<String, Object> inv = invoices.get(0);
            BigDecimal net = (BigDecimal) inv.get("net_amount");
            BigDecimal prevPaid = (BigDecimal) inv.get("paid_amount");
            BigDecimal newPaid = prevPaid.add(amount);
            if (newPaid.compareTo(net) > 0) {
                throw bad("Payment amount exceeds invoice balance for feeInvoiceId " + feeInvoiceId);
            }

            jdbc.update("""
                    INSERT INTO manacommunity.education_fee_payments
                    (institution_id, community_id, fee_invoice_id, amount, method, reference, status, verified, recorded_by, verified_by, verified_at)
                    VALUES (?,?,?,?,?,?, 'VERIFIED', TRUE, ?, ?, NOW())
                    """, institutionId, communityId, feeInvoiceId, amount, method, reference.trim(), actorUserId, actorUserId);

            String invoiceStatus = newPaid.compareTo(net) == 0 ? "PAID" : "PARTIAL";
            jdbc.update("UPDATE manacommunity.education_fee_invoices SET paid_amount=?, status=? WHERE id=?",
                    newPaid, invoiceStatus, feeInvoiceId);
            Long sharedInvoiceId = longId(inv.get("invoice_id"));
            if (sharedInvoiceId != null) {
                jdbc.update("UPDATE finance_invoice SET status=?, updated_at=NOW() WHERE id=?",
                        invoiceStatus, sharedInvoiceId);
            }
            if (extId != null && !extId.isBlank()) {
                upsertMapping(connectorId, institutionId, communityId, "FEE_INVOICE", feeInvoiceId, extId.trim());
            }
            localIds.add(feeInvoiceId);
        }
        return new WebhookSyncOutcome("FEES", "RECORD_SYNC", records.size(), localIds.size(), localIds);
    }

    private WebhookSyncOutcome ingestWebhookExamMarks(
            long connectorId,
            long institutionId,
            long communityId,
            Long actorUserId,
            List<Map<String, Object>> records
    ) {
        List<Long> localIds = new ArrayList<>(records.size());
        for (Map<String, Object> rec : records) {
            Long examId = longId(rec.get("examinationId"));
            if (examId == null) {
                throw bad("MARKS webhook records require examinationId");
            }
            long studentId = resolveWebhookStudentId(institutionId, communityId, rec);
            BigDecimal score;
            try {
                Object rawScore = rec.get("score");
                if (rawScore == null) throw new IllegalArgumentException();
                score = new BigDecimal(String.valueOf(rawScore));
            } catch (Exception ex) {
                throw bad("MARKS webhook records require numeric score");
            }
            if (score.signum() < 0) {
                throw bad("Exam score cannot be negative");
            }
            Integer examCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=?",
                    Integer.class, examId, institutionId, communityId);
            if (examCount == null || examCount == 0) {
                throw bad("Examination not found: " + examId);
            }
            Long markId = jdbc.queryForObject("""
                    INSERT INTO manacommunity.education_exam_marks
                    (institution_id, community_id, examination_id, student_id, score, grade, remarks, graded_by)
                    VALUES (?,?,?,?,?,?,?,?)
                    ON CONFLICT (examination_id, student_id)
                    DO UPDATE SET score=EXCLUDED.score, grade=EXCLUDED.grade, remarks=EXCLUDED.remarks,
                                  graded_by=EXCLUDED.graded_by, graded_at=NOW()
                    RETURNING id
                    """, Long.class, institutionId, communityId, examId, studentId,
                    score, str(rec.get("grade")), str(rec.get("remarks")), actorUserId);
            String extId = str(rec.get("externalId"));
            if (extId != null && !extId.isBlank()) {
                upsertMapping(connectorId, institutionId, communityId, "EXAM_MARK", markId, extId.trim());
            }
            localIds.add(markId);
        }
        return new WebhookSyncOutcome("MARKS", "RECORD_SYNC", records.size(), localIds.size(), localIds);
    }

    private long resolveWebhookStudentId(long institutionId, long communityId, Map<String, Object> rec) {
        Long studentId = longId(rec.get("studentId"));
        if (studentId != null) {
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",
                    Integer.class, studentId, institutionId, communityId);
            if (exists != null && exists > 0) return studentId;
        }
        String extStuId = str(rec.get("externalStudentId"));
        if (extStuId != null && !extStuId.isBlank()) {
            Long mapped = resolveMappedLocalId(institutionId, "STUDENT", extStuId.trim());
            if (mapped != null) return mapped;
        }
        String admNo = str(rec.get("admissionNumber"));
        if (admNo != null && !admNo.isBlank()) {
            List<Long> ids = jdbc.queryForList(
                    "SELECT id FROM manacommunity.education_students WHERE institution_id=? AND community_id=? AND admission_number=?",
                    Long.class, institutionId, communityId, admNo.trim());
            if (!ids.isEmpty()) return ids.get(0);
        }
        throw bad("Unable to resolve student by studentId, externalStudentId mapping, or admissionNumber");
    }

    private Long resolveMappedLocalId(long institutionId, String entityType, String externalId) {
        if (externalId == null || externalId.isBlank()) return null;
        List<Long> ids = jdbc.queryForList(
                "SELECT local_id FROM manacommunity.education_edusys_external_mappings WHERE institution_id=? AND entity_type=? AND external_id=?",
                Long.class, institutionId, entityType, externalId.trim());
        return ids.isEmpty() ? null : ids.get(0);
    }

    private Long resolveWebhookActorUserId(long institutionId, long communityId, Long connectorOwnerId) {
        if (connectorOwnerId != null) return connectorOwnerId;
        List<Long> admins = jdbc.queryForList("""
                SELECT user_id FROM manacommunity.education_institution_members
                WHERE institution_id=? AND community_id=? AND status='ACTIVE' AND role IN ('OWNER','ADMIN','PRINCIPAL')
                ORDER BY id ASC LIMIT 1
                """, Long.class, institutionId, communityId);
        if (!admins.isEmpty()) return admins.get(0);
        throw bad("No active institution administrator found to attribute webhook sync");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonObjectStrict(String raw) {
        if (raw == null || raw.isBlank()) throw bad("Webhook payload cannot be empty");
        try {
            Object parsed = mapper.readValue(raw, Object.class);
            if (!(parsed instanceof Map<?, ?> rawMap)) {
                throw bad("Webhook payload must be a JSON object");
            }
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                if (entry.getKey() != null) out.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return out;
        } catch (ResponseStatusException rse) {
            throw rse;
        } catch (Exception ex) {
            throw bad("Invalid JSON webhook payload");
        }
    }

    private record ExportSpec(String scope, String entityType, String payloadKey, String sql, String incrementalSql) {}

    private record DeadLetterCandidate(String entityType, Long localId, Map<String, Object> payload, String error, int retryCount) {}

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
            List<Map<String, Object>> sampleStudents,
            List<DeadLetterCandidate> deadLetters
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
            Set<String> allowedScopes,
            boolean dryRun,
            int pageSize,
            java.sql.Timestamp incrementalSince
    ) {
        boolean all = "ALL".equals(entityScope);
        List<ExportSpec> specs = List.of(
                new ExportSpec("STUDENTS", "STUDENT", "students", """
                        SELECT id, student_code, admission_number, given_name, family_name, email, phone, status, branch_id, admission_date
                        FROM manacommunity.education_students
                        WHERE institution_id=? AND community_id=?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """, """
                        SELECT id, student_code, admission_number, given_name, family_name, email, phone, status, branch_id, admission_date
                        FROM manacommunity.education_students
                        WHERE institution_id=? AND community_id=? AND COALESCE(updated_at, created_at) >= ?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """),
                new ExportSpec("FEES", "FEE_INVOICE", "feeInvoices", """
                        SELECT id, student_id, academic_year_id, structure_id, gross_amount, discount_amount, net_amount, paid_amount, (net_amount - paid_amount) AS balance_amount, status, created_at
                        FROM manacommunity.education_fee_invoices
                        WHERE institution_id=? AND community_id=?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """, """
                        SELECT id, student_id, academic_year_id, structure_id, gross_amount, discount_amount, net_amount, paid_amount, (net_amount - paid_amount) AS balance_amount, status, created_at
                        FROM manacommunity.education_fee_invoices
                        WHERE institution_id=? AND community_id=? AND created_at >= ?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """),
                new ExportSpec("ATTENDANCE", "ATTENDANCE", "attendanceRecords", """
                        SELECT id, student_id, enrollment_id, section_id, academic_year_id, timetable_entry_id, attendance_date, status, note, recorded_at
                        FROM manacommunity.education_attendance_records
                        WHERE institution_id=? AND community_id=?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """, """
                        SELECT id, student_id, enrollment_id, section_id, academic_year_id, timetable_entry_id, attendance_date, status, note, recorded_at
                        FROM manacommunity.education_attendance_records
                        WHERE institution_id=? AND community_id=? AND recorded_at >= ?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """),
                new ExportSpec("MARKS", "EXAM_MARK", "examMarks", """
                        SELECT id, examination_id, student_id, score, grade, remarks, graded_at
                        FROM manacommunity.education_exam_marks
                        WHERE institution_id=? AND community_id=?
                        ORDER BY id ASC LIMIT ? OFFSET ?
                        """, """
                        SELECT id, examination_id, student_id, score, grade, remarks, graded_at
                        FROM manacommunity.education_exam_marks
                        WHERE institution_id=? AND community_id=? AND graded_at >= ?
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
        List<DeadLetterCandidate> deadLetters = new ArrayList<>();

        for (ExportSpec spec : specs) {
            if (!allowedScopes.contains(spec.scope())) {
                continue;
            }
            if (!all && !spec.scope().equals(entityScope)) {
                continue;
            }
            int offset = 0;
            int page = 0;
            int entityTotal = 0;
            int entitySucceeded = 0;
            int entityFailed = 0;

            while (true) {
                List<Map<String, Object>> rows = incrementalSince == null
                        ? jdbc.queryForList(spec.sql(), institutionId, communityId, pageSize, offset)
                        : jdbc.queryForList(spec.incrementalSql(), institutionId, communityId, incrementalSince, pageSize, offset);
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
                                "status", "SIMULATED"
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
                    deadLetters.addAll(push.deadLetters());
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
                sampleStudents,
                deadLetters
        );
    }

    private record BatchPushResult(int succeeded, int failed, String error, List<Map<String, Object>> acks, List<DeadLetterCandidate> deadLetters) {}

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

        String syncPath = resolveEndpointPath(connector.get("sync_path"), DEFAULT_SYNC_PATH);
        URI targetUri = resolveLiveCallUri(str(connector.get("base_url")), syncPath);
        RestTemplate rt = createRestTemplate();

        ResponseEntity<String> resp = null;
        String lastFailure = null;
        int attemptsUsed = 0;
        for (int attempt = 0; attempt <= MAX_EXPORT_RETRIES; attempt++) {
            attemptsUsed = attempt;
            try {
                resp = rt.postForEntity(targetUri, new HttpEntity<>(batchPayload, headers), String.class);
                if (resp.getStatusCode().is2xxSuccessful()) {
                    lastFailure = null;
                    break;
                }
                lastFailure = "Remote HTTP " + resp.getStatusCode().value();
                if (!resp.getStatusCode().is5xxServerError() || attempt == MAX_EXPORT_RETRIES) {
                    return failWholeBatch(entityType, page, rows, lastFailure, attemptsUsed);
                }
            } catch (Exception ex) {
                lastFailure = truncate("Live push failed: " + ex.getMessage(), 490);
                if (attempt == MAX_EXPORT_RETRIES) {
                    return failWholeBatch(entityType, page, rows, lastFailure, attemptsUsed);
                }
            }
            sleepRetryBackoff(attempt + 1);
        }

        if (resp == null || !resp.getStatusCode().is2xxSuccessful()) {
            return failWholeBatch(entityType, page, rows,
                    lastFailure != null ? lastFailure : "Unknown live push failure", attemptsUsed);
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
            List<DeadLetterCandidate> dlq = new ArrayList<>();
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
                    dlq.add(new DeadLetterCandidate(entityType, localId, row, truncate(reason, 490), attemptsUsed));
                    acks.add(Map.of(
                            "entityType", entityType,
                            "localId", localId != null ? localId : 0L,
                            "page", page,
                            "status", "FAILED",
                            "error", truncate(reason, 200)
                    ));
                }
            }
            return new BatchPushResult(ok, fail, firstErr, acks, dlq);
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
        return new BatchPushResult(rows.size(), 0, null, acks, List.of());
    }

    private static BatchPushResult failWholeBatch(
            String entityType, int page, List<Map<String, Object>> rows, String err, int retryCount) {
        List<Map<String, Object>> acks = new ArrayList<>(rows.size());
        List<DeadLetterCandidate> dlq = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Long localId = longId(row.get("id"));
            dlq.add(new DeadLetterCandidate(entityType, localId, row, truncate(err, 490), retryCount));
            acks.add(Map.of(
                    "entityType", entityType,
                    "localId", localId != null ? localId : 0L,
                    "page", page,
                    "status", "FAILED",
                    "error", truncate(err, 200)
            ));
        }
        return new BatchPushResult(0, rows.size(), err, acks, dlq);
    }

    private void persistDeadLetters(
            long connectorId, long institutionId, long communityId, Long runId, List<DeadLetterCandidate> candidates) {
        for (DeadLetterCandidate dl : candidates) {
            jdbc.update("""
                    INSERT INTO manacommunity.education_edusys_dead_letters
                    (connector_id, institution_id, community_id, sync_run_id, entity_type, local_id, payload, error_message, retry_count, status)
                    VALUES (?,?,?,?,?,?,?::jsonb,?,?,'PENDING')
                    """, connectorId, institutionId, communityId, runId,
                    dl.entityType(), dl.localId(), writeJson(dl.payload()), dl.error(), dl.retryCount());
        }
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

    private void validateBaseUrlForMode(String baseUrl, String syncMode) {
        if ("sandbox://edusys.local".equals(baseUrl)) {
            if ("LIVE".equalsIgnoreCase(syncMode)) {
                throw bad("sandbox://edusys.local cannot be used when syncMode is LIVE; configure an allowlisted HTTPS EduSys URL");
            }
            return;
        }
        if (baseUrl.startsWith("sandbox://")) {
            throw bad("Only sandbox://edusys.local is permitted for sandbox simulation");
        }
        validateOutboundHttpsTarget(baseUrl);
    }

    /** SSRF guard: requires HTTPS port 443, vendor domain allowlist, public routable DNS resolution, and no credentials/queries. */
    private void validateOutboundHttpsTarget(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw bad("External EduSys baseUrl is required");
        }
        URI uri;
        try {
            uri = URI.create(baseUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw bad("Malformed EduSys baseUrl");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw bad("External EduSys baseUrl must use https:// (plain http:// is blocked)");
        }
        if (uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getFragment() != null) {
            throw bad("EduSys baseUrl must not include userinfo, query parameters, or fragments");
        }
        int port = uri.getPort();
        if (port != -1 && port != 443) {
            throw bad("External EduSys baseUrl must use standard HTTPS port 443");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw bad("EduSys baseUrl must contain a valid hostname");
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT).replaceAll("\\.+$", "");
        if (!isAllowedVendorDomain(normalizedHost)) {
            throw bad("Host '" + normalizedHost + "' is not in the configured EduSys vendor domain allowlist");
        }
        InetAddress[] resolved;
        try {
            resolved = resolveHostAddresses(normalizedHost);
        } catch (Exception ex) {
            throw bad("Unable to resolve EduSys hostname '" + normalizedHost + "'");
        }
        if (resolved == null || resolved.length == 0) {
            throw bad("EduSys hostname resolved to no addresses");
        }
        for (InetAddress addr : resolved) {
            if (!isPublicRoutableIp(addr)) {
                throw bad("SSRF blocked: EduSys hostname resolved to non-public or internal IP address");
            }
        }
    }

    private boolean isAllowedVendorDomain(String normalizedHost) {
        if (allowedDomainsCsv == null || allowedDomainsCsv.isBlank()) return false;
        for (String raw : allowedDomainsCsv.split(",")) {
            String domain = raw.trim().toLowerCase(Locale.ROOT).replaceAll("^\\.+|\\.+$", "");
            if (domain.isEmpty()) continue;
            if (normalizedHost.equals(domain) || normalizedHost.endsWith("." + domain)) {
                return true;
            }
        }
        return false;
    }

    protected InetAddress[] resolveHostAddresses(String host) throws IOException {
        return InetAddress.getAllByName(host);
    }

    private static boolean isPublicRoutableIp(InetAddress addr) {
        if (addr == null
                || addr.isAnyLocalAddress()
                || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress()
                || addr.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = addr.getAddress();
        if (addr instanceof Inet4Address || bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            if (b0 == 0 || b0 == 10 || b0 == 127) return false;
            if (b0 == 100 && b1 >= 64 && b1 <= 127) return false; // CGNAT 100.64.0.0/10
            if (b0 == 169 && b1 == 254) return false; // Link-local / cloud IMDS
            if (b0 == 172 && b1 >= 16 && b1 <= 31) return false;
            if (b0 == 192 && b1 == 168) return false;
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return false; // Benchmarking
            if (b0 >= 224) return false; // Multicast & reserved
            return true;
        }
        if (bytes.length == 16) {
            int firstByte = bytes[0] & 0xFF;
            if ((firstByte & 0xFE) == 0xFC) return false; // IPv6 Unique Local fc00::/7
            return true;
        }
        return false;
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

    private static Set<String> parseEnabledScopes(Map<String, Object> connector) {
        Object rawObj = connector != null ? connector.get("enabled_scopes") : null;
        if (rawObj == null) {
            return new LinkedHashSet<>(VALID_SCOPES);
        }
        String raw = String.valueOf(rawObj);
        Set<String> out = new LinkedHashSet<>();
        for (String token : raw.split(",")) {
            String trimmed = token.trim().toUpperCase(Locale.ROOT);
            if (!trimmed.isEmpty() && VALID_SCOPES.contains(trimmed)) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static void requireVerifiedEndpointsIfLive(Map<String, Object> connector) {
        if (!Boolean.TRUE.equals(connector.get("endpoints_verified"))) {
            throw bad("Live EduSys outbound calls are blocked until vendor-provided healthPath and syncPath are confirmed (endpoints_verified=true)");
        }
    }

    private static void requireNonExpiredCredential(Map<String, Object> connector) {
        Object rawExp = connector != null ? connector.get("credential_expires_at") : null;
        if (rawExp == null) return;
        Instant expiresAt = toInstant(rawExp);
        if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                    "EduSys outbound API credential expired at " + expiresAt + "; rotate apiKey before syncing");
        }
    }

    private static Instant toInstant(Object value) {
        if (value instanceof Instant inst) return inst;
        if (value instanceof java.sql.Timestamp ts) return ts.toInstant();
        if (value instanceof java.util.Date d) return d.toInstant();
        if (value instanceof CharSequence cs) {
            try {
                return Instant.parse(cs.toString().trim());
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private static java.sql.Timestamp parseSqlTimestamp(String raw, String field) {
        try {
            return java.sql.Timestamp.from(Instant.parse(raw.trim()));
        } catch (Exception ex) {
            throw bad(field + " must be a valid ISO-8601 UTC timestamp (e.g. 2027-01-01T00:00:00Z)");
        }
    }

    private static java.sql.Timestamp resolveIncrementalSince(Map<String, Object> body, Map<String, Object> connector) {
        if (body == null) return null;
        Object rawSince = body.get("since");
        if (rawSince != null && !String.valueOf(rawSince).isBlank()) {
            return parseSqlTimestamp(String.valueOf(rawSince), "since");
        }
        if (parseBooleanFlag(body.get("incremental"))) {
            Instant lastSynced = toInstant(connector.get("last_synced_at"));
            return lastSynced != null ? java.sql.Timestamp.from(lastSynced) : null;
        }
        return null;
    }

    private static void validateWebhookTimestampWindow(String rawTs) {
        Instant sentAt = null;
        try {
            long epochSeconds = Long.parseLong(rawTs.trim());
            sentAt = Instant.ofEpochSecond(epochSeconds);
        } catch (NumberFormatException ignored) {
            try {
                sentAt = Instant.parse(rawTs.trim());
            } catch (Exception ex) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid X-EduSys-Timestamp header");
            }
        }
        long skewSeconds = Math.abs(Instant.now().getEpochSecond() - sentAt.getEpochSecond());
        if (skewSeconds > WEBHOOK_REPLAY_WINDOW_SECONDS) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                    "EduSys webhook timestamp outside " + WEBHOOK_REPLAY_WINDOW_SECONDS + "s replay window");
        }
    }

    private static String validateEndpointPath(String rawPath, String fieldName) {
        String p = rawPath == null ? "" : rawPath.trim();
        if (!p.startsWith("/") || p.contains("..") || p.contains("://") || p.matches(".*\\s+.*")) {
            throw bad(fieldName + " must be a relative path starting with / (e.g. /health or /api/v1/sync)");
        }
        return p;
    }

    private static String resolveEndpointPath(Object value, String fallback) {
        String s = str(value);
        return (s == null || s.isBlank()) ? fallback : s.trim();
    }

    private static boolean parseBooleanFlag(Object val) {
        if (val instanceof Boolean b) return b;
        return val != null && "true".equalsIgnoreCase(String.valueOf(val).trim());
    }

    protected void sleepRetryBackoff(int attempt) {
        try {
            Thread.sleep(50L * attempt);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    protected URI resolveLiveCallUri(String baseUrl, String path) {
        return URI.create(stripTrailingSlash(baseUrl) + path);
    }

    private static boolean isSandbox(Map<String, Object> connector) {
        String baseUrl = str(connector.get("base_url"));
        return baseUrl == null || baseUrl.startsWith("sandbox://");
    }

    protected RestTemplate createRestTemplate() {
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws IOException {
                super.prepareConnection(connection, httpMethod);
                connection.setInstanceFollowRedirects(false);
            }
        };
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
