package com.manacommunity.api.education;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.education.service.EducationEduSysService;
import com.manacommunity.api.security.FieldEncryptionService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EducationEduSysServiceTest {

    @Mock
    private JdbcTemplate jdbc;

    private EducationEduSysService service;
    private FieldEncryptionService fieldEncryption;
    private UserPrincipal admin;

    private static InetAddress publicExampleIp() {
        try {
            return InetAddress.getByAddress("edusys.example.edu", new byte[]{(byte) 93, (byte) 184, (byte) 216, 34});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @BeforeEach
    void setUp() {
        fieldEncryption = new FieldEncryptionService("0123456789abcdef0123456789abcdef", null);
        service = new EducationEduSysService(jdbc, new ObjectMapper(), fieldEncryption) {
            @Override
            protected InetAddress[] resolveHostAddresses(String host) {
                return new InetAddress[]{publicExampleIp()};
            }
        };
        admin = new UserPrincipal(1L, "principal@school.mana", "pw",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), null, 7L);
    }

    @Test
    void testConnectionInSandboxModeReportsSimulatedAndNeverConnected() {
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("PRINCIPAL");
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L,
                        "institution_id", 9L,
                        "community_id", 7L,
                        "tenant_code", "DPS-09",
                        "base_url", "sandbox://edusys.local",
                        "sync_mode", "DRY_RUN"
                )));

        Map<String, Object> result = service.testConnection(admin, 9L);
        assertThat(result.get("connected")).isEqualTo(false);
        assertThat(result.get("simulated")).isEqualTo(true);
        assertThat(result.get("status")).isEqualTo("SIMULATED");
        assertThat(result.get("syncMode")).isEqualTo("DRY_RUN");
        verify(jdbc).update(contains("UPDATE manacommunity.education_edusys_connectors"),
                eq("SIMULATED"), isNull(), eq(9L), eq(7L));
    }

    @Test
    void runExportDryRunLogsRunSummaryWithoutMutatingRemote() {
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L,
                        "institution_id", 9L,
                        "community_id", 7L,
                        "tenant_code", "DPS-09",
                        "base_url", "sandbox://edusys.local",
                        "sync_mode", "DRY_RUN"
                )));
        when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of(Map.of("id", 101L, "admission_number", "A-101", "given_name", "Riya")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_fee_invoices"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of(Map.of("id", 201L, "student_id", 101L, "net_amount", 5000, "paid_amount", 0)));
        when(jdbc.queryForList(contains("FROM manacommunity.education_attendance_records"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of(
                        Map.of("id", 301L, "student_id", 101L, "status", "PRESENT"),
                        Map.of("id", 302L, "student_id", 101L, "status", "ABSENT")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_exam_marks"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of(Map.of("id", 401L, "student_id", 101L, "score", 92)));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(888L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(888L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 888L, "status", "SIMULATED", "records_processed", 5, "dry_run", true));

        Map<String, Object> run = service.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "dryRun", true));
        assertThat(run.get("status")).isEqualTo("SIMULATED");
        assertThat(run.get("records_processed")).isEqualTo(5);

        ArgumentCaptor<Object[]> insertArgs = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), insertArgs.capture());
        Object[] args = insertArgs.getValue();
        assertThat(args[6]).isEqualTo("SIMULATED");
        assertThat(args[7]).isEqualTo(5);
        assertThat(args[8]).isEqualTo(5);
        assertThat(args[9]).isEqualTo(0);
        assertThat(String.valueOf(args[10]))
                .contains("\"attendanceRecordsCount\":2")
                .contains("\"examMarksCount\":1")
                .contains("\"SIMULATED\"")
                .contains("\"acknowledgements\"");
    }

    @Test
    void livePaginatedExportStreamsAllPagesAndReconcilesPerRecordAcknowledgements() {
        String apiKeyEnc = fieldEncryption.encrypt("live-edusys-token");
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu",
                        "sync_mode", "LIVE", "api_key_enc", apiKeyEnc,
                        "endpoints_verified", true, "enabled_scopes", "STUDENTS,ATTENDANCE,FEES,MARKS"
                )));

        // Page 1 (offset 0, pageSize 2) + Page 2 (offset 2, pageSize 2) across STUDENTS, plus actual ATTENDANCE & MARKS
        when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L), eq(2), eq(0)))
                .thenReturn(List.of(
                        Map.of("id", 101L, "admission_number", "A-101", "given_name", "Riya"),
                        Map.of("id", 102L, "admission_number", "A-102", "given_name", "Kabir")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L), eq(2), eq(2)))
                .thenReturn(List.of(Map.of("id", 103L, "admission_number", "A-103", "given_name", "Ananya")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_fee_invoices"), eq(9L), eq(7L), eq(2), eq(0)))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("FROM manacommunity.education_attendance_records"), eq(9L), eq(7L), eq(2), eq(0)))
                .thenReturn(List.of(Map.of("id", 301L, "student_id", 101L, "status", "PRESENT")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_exam_marks"), eq(9L), eq(7L), eq(2), eq(0)))
                .thenReturn(List.of(Map.of("id", 401L, "student_id", 101L, "score", 88)));

        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(999L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(999L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 999L, "status", "PARTIAL", "records_processed", 5, "records_succeeded", 4, "records_failed", 1));

        RestTemplate mockRt = mock(RestTemplate.class);
        EducationEduSysService spyService = new EducationEduSysService(jdbc, new ObjectMapper(), fieldEncryption) {
            @Override
            protected InetAddress[] resolveHostAddresses(String host) {
                return new InetAddress[]{publicExampleIp()};
            }
            @Override
            protected RestTemplate createRestTemplate() {
                return mockRt;
            }
        };

        when(mockRt.postForEntity(any(), any(HttpEntity.class), eq(String.class)))
                .thenAnswer(inv -> {
                    HttpEntity<?> entity = inv.getArgument(1);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> payload = (Map<String, Object>) entity.getBody();
                    String type = String.valueOf(payload.get("entityType"));
                    int page = ((Number) payload.get("page")).intValue();
                    if ("STUDENT".equals(type) && page == 1) {
                        return ResponseEntity.ok("""
                                {"acknowledgements":[
                                  {"localId":101,"externalId":"ES-101","status":"SUCCESS"},
                                  {"localId":102,"status":"FAILED","error":"Duplicate admission"}
                                ]}""");
                    }
                    if ("STUDENT".equals(type) && page == 2) {
                        return ResponseEntity.ok("""
                                {"acknowledgements":[{"localId":103,"externalId":"ES-103","status":"SUCCESS"}]}""");
                    }
                    if ("ATTENDANCE".equals(type)) {
                        return ResponseEntity.ok("""
                                {"acknowledgements":[{"localId":301,"externalId":"ES-ATT-301","status":"SUCCESS"}]}""");
                    }
                    return ResponseEntity.ok("""
                            {"acknowledgements":[{"localId":401,"externalId":"ES-MRK-401","status":"SUCCESS"}]}""");
                });

        Map<String, Object> run = spyService.runSync(admin, 9L, Map.of(
                "direction", "EXPORT_TO_EDUSYS",
                "entityScope", "ALL",
                "dryRun", false,
                "pageSize", 2
        ));

        assertThat(run.get("status")).isEqualTo("PARTIAL");
        assertThat(run.get("records_processed")).isEqualTo(5);
        assertThat(run.get("records_succeeded")).isEqualTo(4);
        assertThat(run.get("records_failed")).isEqualTo(1);

        // External mappings saved ONLY for acknowledged successes (#101, #103, #301, #401)
        verify(jdbc).update(contains("education_edusys_external_mappings"), eq(55L), eq(9L), eq(7L), eq("STUDENT"), eq(101L), eq("ES-101"));
        verify(jdbc).update(contains("education_edusys_external_mappings"), eq(55L), eq(9L), eq(7L), eq("STUDENT"), eq(103L), eq("ES-103"));
        verify(jdbc, never()).update(contains("education_edusys_external_mappings"), anyLong(), anyLong(), anyLong(), eq("STUDENT"), eq(102L), anyString());
        verify(jdbc).update(contains("education_edusys_external_mappings"), eq(55L), eq(9L), eq(7L), eq("ATTENDANCE"), eq(301L), eq("ES-ATT-301"));
        verify(jdbc).update(contains("education_edusys_external_mappings"), eq(55L), eq(9L), eq(7L), eq("EXAM_MARK"), eq(401L), eq("ES-MRK-401"));
    }

    @Test
    void inboundWebhookEnforcesHmacSignatureAndLogsVerifiedRun() {
        String secret = "super-edusys-secret-key";
        String encryptedSecret = fieldEncryption.encrypt(secret);
        String payload = "{\"eventType\":\"EDUSYS_ATTENDANCE_PULSE\",\"recordsCount\":4}";
        String validSig = EducationEduSysService.hmacSha256Hex(payload, secret);

        // SECURITY DEFINER lookup returns ONLY routing metadata — zero secrets
        when(jdbc.queryForList(contains("education_edusys_connector_lookup"), eq(9L)))
                .thenReturn(List.of(Map.of(
                        "connector_id", 55L,
                        "community_id", 7L,
                        "status", "CONNECTED",
                        "sync_mode", "LIVE"
                )));
        when(jdbc.queryForObject(contains("set_config"), eq(String.class), eq("7"))).thenReturn("7");
        when(jdbc.queryForList(contains("SELECT webhook_secret_enc, webhook_secret, created_by, enabled_scopes, status FROM manacommunity.education_edusys_connectors"),
                eq(55L), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of("webhook_secret_enc", encryptedSecret, "created_by", 1L, "enabled_scopes", "STUDENTS,ATTENDANCE,FEES,MARKS", "status", "CONNECTED")));

        ResponseStatusException badSig = catchThrowableOfType(
                () -> service.handleInboundWebhook(9L, "sha256=deadbeef", payload),
                ResponseStatusException.class);
        assertThat(badSig.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(901L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(901L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 901L, "direction", "WEBHOOK_INGEST", "status", "SUCCESS", "records_succeeded", 4));

        Map<String, Object> accepted = service.handleInboundWebhook(9L, "sha256=" + validSig, payload);
        assertThat(accepted.get("direction")).isEqualTo("WEBHOOK_INGEST");
        assertThat(accepted.get("status")).isEqualTo("SUCCESS");
    }

    @Test
    void saveConnectorEncryptsWebhookSecretAtRestAndReturnsMaskedView() {
        String plainSecret = "my-top-secret-webhook-value";
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForList(contains("SELECT id, base_url, api_key_hash, api_key_masked, api_key_enc"), eq(9L), eq(7L)))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("has_outbound_credential"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "webhook_secret_masked", "****alue", "api_key_masked", "****9988"
                )));

        Map<String, Object> saved = service.saveConnector(admin, 9L, Map.of(
                "tenantCode", "DPS-09",
                "baseUrl", "https://edusys.example.edu",
                "apiKey", "edusys-api-key-9988",
                "authScheme", "BEARER",
                "webhookSecret", plainSecret
        ));
        assertThat(saved.get("webhook_secret_masked")).isEqualTo("****alue");
        assertThat(saved).doesNotContainKey("webhook_secret");
        assertThat(saved).doesNotContainKey("webhook_secret_enc");
        assertThat(saved).doesNotContainKey("api_key_enc");

        ArgumentCaptor<String> apiKeyEncCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> webhookEncCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(contains("api_key_enc, api_key_secret_ref, auth_scheme, auth_header_name"),
                eq(9L), eq(7L), eq("DPS-09"), eq("https://edusys.example.edu"),
                anyString(), eq("****9988"), apiKeyEncCaptor.capture(), isNull(), eq("BEARER"), eq("Authorization"),
                webhookEncCaptor.capture(), eq("****alue"),
                eq("/health"), eq("/api/v1/sync"), eq(false), isNull(), isNull(), isNull(),
                eq("DRY_RUN"), eq("STUDENTS,ATTENDANCE,FEES,MARKS"), eq(1L));
        assertThat(apiKeyEncCaptor.getValue()).isNotEqualTo("edusys-api-key-9988");
        assertThat(fieldEncryption.decrypt(apiKeyEncCaptor.getValue())).isEqualTo("edusys-api-key-9988");
        assertThat(webhookEncCaptor.getValue()).isNotEqualTo(plainSecret);
        assertThat(fieldEncryption.decrypt(webhookEncCaptor.getValue())).isEqualTo(plainSecret);
    }

    @Test
    void liveOutboundRequestsSendDecryptedCredentialAndRejectMissingCredential() {
        org.springframework.web.client.RestTemplate mockRt = mock(org.springframework.web.client.RestTemplate.class);
        EducationEduSysService liveService = new EducationEduSysService(jdbc, new ObjectMapper(), fieldEncryption) {
            @Override
            protected InetAddress[] resolveHostAddresses(String host) {
                return new InetAddress[]{publicExampleIp()};
            }
            @Override
            protected org.springframework.web.client.RestTemplate createRestTemplate() {
                return mockRt;
            }
        };

        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");

        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu",
                        "sync_mode", "LIVE", "endpoints_verified", true,
                        "auth_scheme", "BEARER", "auth_header_name", "Authorization"
                )));
        ResponseStatusException noCred = catchThrowableOfType(
                () -> liveService.testConnection(admin, 9L), ResponseStatusException.class);
        assertThat(noCred.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        String encKey = fieldEncryption.encrypt("edusys-live-key-123");
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu",
                        "sync_mode", "LIVE", "api_key_enc", encKey, "endpoints_verified", true,
                        "auth_scheme", "BEARER", "auth_header_name", "Authorization"
                )));
        when(mockRt.exchange(any(), eq(org.springframework.http.HttpMethod.GET), any(), eq(String.class)))
                .thenReturn(org.springframework.http.ResponseEntity.ok("{\"ok\":true}"));

        Map<String, Object> health = liveService.testConnection(admin, 9L);
        assertThat(health.get("connected")).isEqualTo(true);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<org.springframework.http.HttpEntity<?>> healthReq = ArgumentCaptor.forClass(org.springframework.http.HttpEntity.class);
        verify(mockRt).exchange(eq(java.net.URI.create("https://edusys.example.edu/health")),
                eq(org.springframework.http.HttpMethod.GET), healthReq.capture(), eq(String.class));
        assertThat(healthReq.getValue().getHeaders().getFirst("Authorization")).isEqualTo("Bearer edusys-live-key-123");
        assertThat(healthReq.getValue().getHeaders().getFirst("X-EduSys-Tenant")).isEqualTo("DPS-09");

        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu",
                        "sync_mode", "LIVE", "api_key_enc", encKey, "endpoints_verified", true,
                        "auth_scheme", "API_KEY_HEADER", "auth_header_name", "X-EduSys-Api-Key"
                )));
        when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of(Map.of("id", 101L, "admission_number", "A-101", "given_name", "Riya")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_fee_invoices"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("FROM manacommunity.education_attendance_records"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("FROM manacommunity.education_exam_marks"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of());
        when(mockRt.postForEntity(any(), any(), eq(String.class)))
                .thenReturn(org.springframework.http.ResponseEntity.ok("{\"acknowledgements\":[{\"localId\":101,\"externalId\":\"ES-101\",\"status\":\"SUCCESS\"}]}"));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(912L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(912L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 912L, "status", "SYNCED"));

        Map<String, Object> syncRes = liveService.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "dryRun", false));
        assertThat(syncRes.get("status")).isEqualTo("SYNCED");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<org.springframework.http.HttpEntity<?>> syncReq = ArgumentCaptor.forClass(org.springframework.http.HttpEntity.class);
        verify(mockRt).postForEntity(eq(java.net.URI.create("https://edusys.example.edu/api/v1/sync")),
                syncReq.capture(), eq(String.class));
        assertThat(syncReq.getValue().getHeaders().getFirst("X-EduSys-Api-Key")).isEqualTo("edusys-live-key-123");
    }

    @Test
    void importFromEduSysRejectsMissingEmptyOrMalformedRecords() {
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu", "sync_mode", "LIVE"
                )));

        ResponseStatusException missingRecords = catchThrowableOfType(
                () -> service.runSync(admin, 9L, Map.of("direction", "IMPORT_FROM_EDUSYS", "dryRun", false)),
                ResponseStatusException.class);
        assertThat(missingRecords.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseStatusException emptyRecords = catchThrowableOfType(
                () -> service.runSync(admin, 9L, Map.of("direction", "IMPORT_FROM_EDUSYS", "dryRun", false, "records", List.of())),
                ResponseStatusException.class);
        assertThat(emptyRecords.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseStatusException missingName = catchThrowableOfType(
                () -> service.runSync(admin, 9L, Map.of(
                        "direction", "IMPORT_FROM_EDUSYS",
                        "dryRun", false,
                        "records", List.of(Map.of("admissionNumber", "ADM-1"))
                )),
                ResponseStatusException.class);
        assertThat(missingName.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        verify(jdbc, never()).queryForObject(contains("INSERT INTO manacommunity.education_students"), eq(Long.class), any(Object[].class));
    }

    @Test
    void importFromEduSysProcessesSuppliedTestRecordsOnly() {
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu", "sync_mode", "LIVE"
                )));
        when(jdbc.queryForList(contains("FROM manacommunity.education_branches"), eq(Long.class), eq(9L), eq(7L)))
                .thenReturn(List.of(12L));
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM manacommunity.education_students"), eq(Integer.class), eq(9L), eq(7L), eq("TEST-ADM-01")))
                .thenReturn(0);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_students"), eq(Long.class), any(Object[].class)))
                .thenReturn(701L);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(910L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(910L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 910L, "direction", "IMPORT_FROM_EDUSYS", "status", "SUCCESS", "records_succeeded", 1));

        Map<String, Object> run = service.runSync(admin, 9L, Map.of(
                "direction", "IMPORT_FROM_EDUSYS",
                "dryRun", false,
                "records", List.of(Map.of("externalId", "TEST-EXT-1", "admissionNumber", "TEST-ADM-01", "givenName", "TestLearner"))
        ));
        assertThat(run.get("status")).isEqualTo("SUCCESS");
        assertThat(run.get("records_succeeded")).isEqualTo(1);
    }

    private String stubWebhookHandshake(String payload) {
        String secret = "super-edusys-secret-key";
        String encryptedSecret = fieldEncryption.encrypt(secret);
        String validSig = EducationEduSysService.hmacSha256Hex(payload, secret);

        when(jdbc.queryForList(contains("education_edusys_connector_lookup"), eq(9L)))
                .thenReturn(List.of(Map.of(
                        "connector_id", 55L,
                        "community_id", 7L,
                        "status", "CONNECTED",
                        "sync_mode", "LIVE"
                )));
        when(jdbc.queryForObject(contains("set_config"), eq(String.class), eq("7"))).thenReturn("7");
        when(jdbc.queryForList(contains("SELECT webhook_secret_enc, webhook_secret, created_by, enabled_scopes, status FROM manacommunity.education_edusys_connectors"),
                eq(55L), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of("webhook_secret_enc", encryptedSecret, "created_by", 1L, "enabled_scopes", "STUDENTS,ATTENDANCE,FEES,MARKS", "status", "CONNECTED")));
        return "sha256=" + validSig;
    }

    @Test
    void inboundWebhookStudentSyncUpsertsStudentAndExternalMapping() {
        String payload = """
                {
                  "eventType":"STUDENT_SYNC",
                  "externalBatchId":"WH-STU-1",
                  "records":[
                    {
                      "externalId":"ES-STU-1",
                      "admissionNumber":"ADM-901",
                      "givenName":"Aarav",
                      "familyName":"Patil",
                      "email":"aarav@example.edu",
                      "phone":"9999999999"
                    }
                  ]
                }
                """;
        String sig = stubWebhookHandshake(payload);

        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_external_mappings"),
                eq(Long.class), eq(9L), eq("STUDENT"), eq("ES-STU-1")))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("SELECT id FROM manacommunity.education_students"),
                eq(Long.class), eq(9L), eq(7L), eq("ADM-901")))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("FROM manacommunity.education_branches"), eq(Long.class), eq(9L), eq(7L)))
                .thenReturn(List.of(12L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_students"), eq(Long.class), any(Object[].class)))
                .thenReturn(701L);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(921L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(921L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 921L, "direction", "WEBHOOK_INGEST", "entity_scope", "STUDENTS", "status", "SUCCESS", "records_succeeded", 1));

        Map<String, Object> run = service.handleInboundWebhook(9L, sig, payload);
        assertThat(run.get("status")).isEqualTo("SUCCESS");
        assertThat(run.get("records_succeeded")).isEqualTo(1);

        verify(jdbc).update(contains("education_edusys_external_mappings"), eq(55L), eq(9L), eq(7L), eq("STUDENT"), eq(701L), eq("ES-STU-1"));
        verify(jdbc).update(contains("UPDATE manacommunity.education_edusys_connectors"), eq("SYNCED"), eq(55L), eq(9L), eq(7L));
    }

    @Test
    void inboundWebhookAttendanceSyncResolvesMappedStudentAndUpsertsAttendance() {
        String payload = """
                {
                  "eventType":"ATTENDANCE_SYNC",
                  "records":[
                    {
                      "externalId":"ES-ATT-501",
                      "externalStudentId":"ES-STU-1",
                      "attendanceDate":"2026-12-02",
                      "status":"present",
                      "note":"Synced from biometric gate"
                    }
                  ]
                }
                """;
        String sig = stubWebhookHandshake(payload);

        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_external_mappings"),
                eq(Long.class), eq(9L), eq("STUDENT"), eq("ES-STU-1")))
                .thenReturn(List.of(701L));
        when(jdbc.queryForList(contains("FROM manacommunity.education_student_enrollments"), eq(9L), eq(7L), eq(701L)))
                .thenReturn(List.of(Map.of("id", 41L, "section_id", 15L, "academic_year_id", 3L)));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_attendance_records"), eq(Long.class), any(Object[].class)))
                .thenReturn(801L);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(922L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(922L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 922L, "direction", "WEBHOOK_INGEST", "entity_scope", "ATTENDANCE", "status", "SUCCESS", "records_succeeded", 1));

        Map<String, Object> run = service.handleInboundWebhook(9L, sig, payload);
        assertThat(run.get("status")).isEqualTo("SUCCESS");
        assertThat(run.get("entity_scope")).isEqualTo("ATTENDANCE");

        verify(jdbc).update(contains("education_edusys_external_mappings"), eq(55L), eq(9L), eq(7L), eq("ATTENDANCE"), eq(801L), eq("ES-ATT-501"));
    }

    @Test
    void inboundWebhookFeePaymentSyncIsTransactionalAndIdempotent() {
        String payload = """
                {
                  "eventType":"FEE_PAYMENT_SYNC",
                  "records":[
                    {
                      "feeInvoiceId":301,
                      "externalId":"ES-FEE-INV-301",
                      "reference":"TXN-100",
                      "method":"UPI",
                      "amount":2500.25
                    },
                    {
                      "feeInvoiceId":301,
                      "externalId":"ES-FEE-INV-301",
                      "reference":"TXN-100",
                      "method":"UPI",
                      "amount":2500.25
                    }
                  ]
                }
                """;
        String sig = stubWebhookHandshake(payload);

        when(jdbc.queryForList(contains("FROM manacommunity.education_fee_invoices"), eq(301L), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 301L,
                        "invoice_id", 88L,
                        "net_amount", new BigDecimal("5000.25"),
                        "paid_amount", new BigDecimal("2500.00")
                )));
        when(jdbc.queryForList(contains("FROM manacommunity.education_fee_payments"), eq(Long.class), eq(7L), eq("UPI"), eq("TXN-100")))
                .thenReturn(List.of(), List.of(5001L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(923L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(923L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 923L, "direction", "WEBHOOK_INGEST", "entity_scope", "FEES", "status", "SUCCESS", "records_succeeded", 2));

        Map<String, Object> run = service.handleInboundWebhook(9L, sig, payload);
        assertThat(run.get("status")).isEqualTo("SUCCESS");

        verify(jdbc, times(1)).update(contains("INSERT INTO manacommunity.education_fee_payments"),
                eq(9L), eq(7L), eq(301L), eq(new BigDecimal("2500.25")), eq("UPI"), eq("TXN-100"), eq(1L), eq(1L));
        verify(jdbc, times(1)).update(contains("UPDATE manacommunity.education_fee_invoices"),
                eq(new BigDecimal("5000.25")), eq("PAID"), eq(301L));
        verify(jdbc, times(1)).update(contains("UPDATE finance_invoice"), eq("PAID"), eq(88L));
        verify(jdbc, times(1)).update(contains("education_edusys_external_mappings"),
                eq(55L), eq(9L), eq(7L), eq("FEE_INVOICE"), eq(301L), eq("ES-FEE-INV-301"));
    }

    @Test
    void inboundWebhookMarksSyncUpsertsExamMarksAndMapping() {
        String payload = """
                {
                  "eventType":"MARKS_SYNC",
                  "records":[
                    {
                      "examinationId":601,
                      "studentId":701,
                      "externalId":"ES-MRK-901",
                      "score":94.5,
                      "grade":"A+",
                      "remarks":"Verified"
                    }
                  ]
                }
                """;
        String sig = stubWebhookHandshake(payload);

        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM manacommunity.education_students"), eq(Integer.class), eq(701L), eq(9L), eq(7L)))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM manacommunity.education_examinations"), eq(Integer.class), eq(601L), eq(9L), eq(7L)))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_exam_marks"), eq(Long.class), any(Object[].class)))
                .thenReturn(951L);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(924L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(924L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 924L, "direction", "WEBHOOK_INGEST", "entity_scope", "MARKS", "status", "SUCCESS", "records_succeeded", 1));

        Map<String, Object> run = service.handleInboundWebhook(9L, sig, payload);
        assertThat(run.get("status")).isEqualTo("SUCCESS");
        assertThat(run.get("entity_scope")).isEqualTo("MARKS");

        verify(jdbc).update(contains("education_edusys_external_mappings"), eq(55L), eq(9L), eq(7L), eq("EXAM_MARK"), eq(951L), eq("ES-MRK-901"));
    }

    @Test
    void inboundWebhookRejectsUnknownEventOrInvalidRecords() {
        String unknownEventPayload = "{\"eventType\":\"UNKNOWN_EVENT\",\"records\":[{\"id\":1}]}";
        String unknownSig = stubWebhookHandshake(unknownEventPayload);
        ResponseStatusException unknownEx = catchThrowableOfType(
                () -> service.handleInboundWebhook(9L, unknownSig, unknownEventPayload),
                ResponseStatusException.class);
        assertThat(unknownEx.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        String emptyAttPayload = "{\"eventType\":\"ATTENDANCE_SYNC\",\"records\":[]}";
        String emptySig = stubWebhookHandshake(emptyAttPayload);
        ResponseStatusException emptyEx = catchThrowableOfType(
                () -> service.handleInboundWebhook(9L, emptySig, emptyAttPayload),
                ResponseStatusException.class);
        assertThat(emptyEx.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        String badJson = "{not-valid-json";
        String badJsonSig = stubWebhookHandshake(badJson);
        ResponseStatusException jsonEx = catchThrowableOfType(
                () -> service.handleInboundWebhook(9L, badJsonSig, badJson),
                ResponseStatusException.class);
        assertThat(jsonEx.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void saveConnectorAndOutboundValidationBlockSsrfUrlsAndDisableRedirects() throws Exception {
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");

        // 1. Plain http:// blocked
        ResponseStatusException plainHttp = catchThrowableOfType(
                () -> service.saveConnector(admin, 9L, Map.of("baseUrl", "http://api.edusys.io", "syncMode", "LIVE")),
                ResponseStatusException.class);
        assertThat(plainHttp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 2. Unlisted vendor domain blocked
        ResponseStatusException evilDomain = catchThrowableOfType(
                () -> service.saveConnector(admin, 9L, Map.of("baseUrl", "https://evil.attacker.com", "syncMode", "LIVE")),
                ResponseStatusException.class);
        assertThat(evilDomain.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 3. Non-443 port blocked
        ResponseStatusException badPort = catchThrowableOfType(
                () -> service.saveConnector(admin, 9L, Map.of("baseUrl", "https://api.edusys.io:8443", "syncMode", "LIVE")),
                ResponseStatusException.class);
        assertThat(badPort.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 4. sandbox:// blocked in LIVE mode
        ResponseStatusException sandboxInLive = catchThrowableOfType(
                () -> service.saveConnector(admin, 9L, Map.of("baseUrl", "sandbox://edusys.local", "syncMode", "LIVE")),
                ResponseStatusException.class);
        assertThat(sandboxInLive.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 5. Cloud metadata / private IP DNS resolution blocked (even on an allowlisted domain)
        EducationEduSysService ssrfDnsService = new EducationEduSysService(jdbc, new ObjectMapper(), fieldEncryption) {
            @Override
            protected InetAddress[] resolveHostAddresses(String host) throws java.io.IOException {
                return new InetAddress[]{InetAddress.getByAddress(host, new byte[]{(byte) 169, (byte) 254, (byte) 169, (byte) 254})};
            }
        };
        ResponseStatusException imdsEx = catchThrowableOfType(
                () -> ssrfDnsService.saveConnector(admin, 9L, Map.of("baseUrl", "https://api.edusys.io", "syncMode", "LIVE")),
                ResponseStatusException.class);
        assertThat(imdsEx.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(imdsEx.getReason()).contains("SSRF blocked");

        // 6. Redirects disabled on outbound RestTemplate request factory
        RestTemplate hardenedRt = new EducationEduSysService(jdbc, new ObjectMapper(), fieldEncryption) {
            RestTemplate exposed() { return createRestTemplate(); }
        }.exposed();
        org.springframework.http.client.ClientHttpRequest req = hardenedRt.getRequestFactory()
                .createRequest(java.net.URI.create("https://api.edusys.io/health"), org.springframework.http.HttpMethod.GET);
        java.lang.reflect.Field connField = req.getClass().getDeclaredField("connection");
        connField.setAccessible(true);
        HttpURLConnection rawConn = (HttpURLConnection) connField.get(req);
        assertThat(rawConn.getInstanceFollowRedirects()).isFalse();
    }

    @Test
    void pauseResumeAndRetryEnforcePausedGuardAndReplaySync() {
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "sandbox://edusys.local", "sync_mode", "DRY_RUN", "status", "PAUSED"
                )));
        when(jdbc.queryForList(contains("has_outbound_credential"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of("id", 55L, "institution_id", 9L, "community_id", 7L, "status", "PAUSED")));

        Map<String, Object> pausedView = service.pauseSync(admin, 9L);
        assertThat(pausedView.get("status")).isEqualTo("PAUSED");
        verify(jdbc).update(contains("SET status='PAUSED'"), eq(9L), eq(7L));

        ResponseStatusException pausedRun = catchThrowableOfType(
                () -> service.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "dryRun", true)),
                ResponseStatusException.class);
        assertThat(pausedRun.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        when(jdbc.queryForList(contains("education_edusys_connector_lookup"), eq(9L)))
                .thenReturn(List.of(Map.of("connector_id", 55L, "community_id", 7L, "status", "PAUSED", "sync_mode", "LIVE")));
        ResponseStatusException pausedWebhook = catchThrowableOfType(
                () -> service.handleInboundWebhook(9L, "sha256=abc", "{\"eventType\":\"ATTENDANCE_SYNC\"}"),
                ResponseStatusException.class);
        assertThat(pausedWebhook.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        when(jdbc.queryForList(contains("has_outbound_credential"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of("id", 55L, "institution_id", 9L, "community_id", 7L, "status", "CONFIGURED")));
        Map<String, Object> resumedView = service.resumeSync(admin, 9L);
        assertThat(resumedView.get("status")).isEqualTo("CONFIGURED");
        verify(jdbc).update(contains("SET status='CONFIGURED'"), eq(9L), eq(7L));

        // Retry previous failed export run once active
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "sandbox://edusys.local", "sync_mode", "DRY_RUN", "status", "CONFIGURED"
                )));
        when(jdbc.queryForList(contains("SELECT id, direction, entity_scope, dry_run"), eq(777L), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 777L, "direction", "EXPORT_TO_EDUSYS", "entity_scope", "STUDENTS", "dry_run", true, "diff_summary_json", "{}"
                )));
        when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of(Map.of("id", 101L, "admission_number", "A-101", "given_name", "Riya")));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(950L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(950L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 950L, "status", "SIMULATED", "records_processed", 1));

        Map<String, Object> retried = service.retrySyncRun(admin, 9L, 777L, Map.of());
        assertThat(retried.get("id")).isEqualTo(950L);
        assertThat(retried.get("status")).isEqualTo("SIMULATED");
    }

    @Test
    void runSyncEnforcesEnabledScopesAcrossExportImportAndWebhooks() {
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "sandbox://edusys.local",
                        "sync_mode", "DRY_RUN", "enabled_scopes", "STUDENTS,ATTENDANCE"
                )));

        // Disallowed explicit FEES export throws 403
        ResponseStatusException forbiddenFees = catchThrowableOfType(
                () -> service.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "entityScope", "FEES", "dryRun", true)),
                ResponseStatusException.class);
        assertThat(forbiddenFees.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // ALL export runs ONLY enabled STUDENTS and ATTENDANCE scopes (never FEES/MARKS)
        when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of(Map.of("id", 101L, "admission_number", "A-101", "given_name", "Riya")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_attendance_records"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of(Map.of("id", 301L, "student_id", 101L, "status", "PRESENT")));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(940L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(940L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 940L, "status", "SIMULATED", "records_processed", 2));

        Map<String, Object> partialScopeRun = service.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "entityScope", "ALL", "dryRun", true));
        assertThat(partialScopeRun.get("records_processed")).isEqualTo(2);
        verify(jdbc, never()).queryForList(contains("FROM manacommunity.education_fee_invoices"), anyLong(), anyLong(), anyInt(), anyInt());
        verify(jdbc, never()).queryForList(contains("FROM manacommunity.education_exam_marks"), anyLong(), anyLong(), anyInt(), anyInt());

        // IMPORT_FROM_EDUSYS blocked with 403 when STUDENTS is disabled
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "sandbox://edusys.local",
                        "sync_mode", "DRY_RUN", "enabled_scopes", "ATTENDANCE"
                )));
        ResponseStatusException forbiddenImport = catchThrowableOfType(
                () -> service.runSync(admin, 9L, Map.of(
                        "direction", "IMPORT_FROM_EDUSYS",
                        "records", List.of(Map.of("admissionNumber", "A-1", "givenName", "Test"))
                )),
                ResponseStatusException.class);
        assertThat(forbiddenImport.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // Inbound webhook FEE_PAYMENT_SYNC blocked with 403 when FEES is disabled
        String feePayload = "{\"eventType\":\"FEE_PAYMENT_SYNC\",\"records\":[{\"feeInvoiceId\":1,\"reference\":\"R1\",\"amount\":100}]}";
        String secret = "super-edusys-secret-key";
        String sig = "sha256=" + EducationEduSysService.hmacSha256Hex(feePayload, secret);
        when(jdbc.queryForList(contains("education_edusys_connector_lookup"), eq(9L)))
                .thenReturn(List.of(Map.of("connector_id", 55L, "community_id", 7L, "status", "CONNECTED", "sync_mode", "LIVE")));
        when(jdbc.queryForObject(contains("set_config"), eq(String.class), eq("7"))).thenReturn("7");
        when(jdbc.queryForList(contains("SELECT webhook_secret_enc, webhook_secret, created_by, enabled_scopes, status FROM manacommunity.education_edusys_connectors"),
                eq(55L), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of("webhook_secret_enc", fieldEncryption.encrypt(secret), "created_by", 1L, "enabled_scopes", "STUDENTS,ATTENDANCE", "status", "CONNECTED")));

        ResponseStatusException forbiddenWebhook = catchThrowableOfType(
                () -> service.handleInboundWebhook(9L, sig, feePayload),
                ResponseStatusException.class);
        assertThat(forbiddenWebhook.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void liveModeAndOutboundCallsRequireVendorConfirmedEndpointsAndUnexpiredCredential() {
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");

        ResponseStatusException unverifiedSave = catchThrowableOfType(
                () -> service.saveConnector(admin, 9L, Map.of(
                        "baseUrl", "https://edusys.example.edu",
                        "syncMode", "LIVE",
                        "endpointsVerified", false
                )),
                ResponseStatusException.class);
        assertThat(unverifiedSave.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(unverifiedSave.getReason()).contains("endpointsVerified=true");

        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu",
                        "sync_mode", "LIVE", "endpoints_verified", false,
                        "api_key_enc", fieldEncryption.encrypt("k-1")
                )));
        ResponseStatusException unverifiedTest = catchThrowableOfType(
                () -> service.testConnection(admin, 9L),
                ResponseStatusException.class);
        assertThat(unverifiedTest.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu",
                        "sync_mode", "LIVE", "endpoints_verified", true,
                        "credential_expires_at", java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(60)),
                        "api_key_enc", fieldEncryption.encrypt("k-1")
                )));
        ResponseStatusException expiredTest = catchThrowableOfType(
                () -> service.testConnection(admin, 9L),
                ResponseStatusException.class);
        assertThat(expiredTest.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        RestTemplate mockRt = mock(RestTemplate.class);
        EducationEduSysService customService = new EducationEduSysService(jdbc, new ObjectMapper(), fieldEncryption) {
            @Override
            protected InetAddress[] resolveHostAddresses(String host) {
                return new InetAddress[]{publicExampleIp()};
            }
            @Override
            protected RestTemplate createRestTemplate() {
                return mockRt;
            }
        };
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu",
                        "sync_mode", "LIVE", "endpoints_verified", true,
                        "health_path", "/vendor/v2/ping",
                        "api_key_enc", fieldEncryption.encrypt("k-1")
                )));
        when(mockRt.exchange(any(), eq(org.springframework.http.HttpMethod.GET), any(), eq(String.class)))
                .thenReturn(ResponseEntity.ok("{\"status\":\"up\"}"));

        Map<String, Object> tested = customService.testConnection(admin, 9L);
        assertThat(tested.get("connected")).isEqualTo(true);
        assertThat(tested.get("healthPath")).isEqualTo("/vendor/v2/ping");
        verify(mockRt).exchange(eq(java.net.URI.create("https://edusys.example.edu/vendor/v2/ping")),
                eq(org.springframework.http.HttpMethod.GET), any(), eq(String.class));
    }

    @Test
    void inboundWebhookEnforcesTimestampReplayWindowAndEventIdDeduplication() {
        String payload = "{\"eventType\":\"EDUSYS_ATTENDANCE_PULSE\",\"eventId\":\"EVT-900\",\"recordsCount\":2}";
        String secret = "super-edusys-secret-key";
        String staleTs = String.valueOf(java.time.Instant.now().minusSeconds(600).getEpochSecond());
        String freshTs = String.valueOf(java.time.Instant.now().getEpochSecond());
        String staleSig = "sha256=" + EducationEduSysService.hmacSha256Hex(staleTs + "." + payload, secret);
        String freshSig = "sha256=" + EducationEduSysService.hmacSha256Hex(freshTs + "." + payload, secret);

        when(jdbc.queryForList(contains("education_edusys_connector_lookup"), eq(9L)))
                .thenReturn(List.of(Map.of("connector_id", 55L, "community_id", 7L, "status", "CONNECTED", "sync_mode", "LIVE")));
        when(jdbc.queryForObject(contains("set_config"), eq(String.class), eq("7"))).thenReturn("7");
        when(jdbc.queryForList(contains("SELECT webhook_secret_enc, webhook_secret, created_by, enabled_scopes, status FROM manacommunity.education_edusys_connectors"),
                eq(55L), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of("webhook_secret_enc", fieldEncryption.encrypt(secret), "created_by", 1L, "enabled_scopes", "STUDENTS,ATTENDANCE,FEES,MARKS", "status", "CONNECTED")));

        ResponseStatusException staleEx = catchThrowableOfType(
                () -> service.handleInboundWebhook(9L, staleSig, staleTs, "EVT-900", payload),
                ResponseStatusException.class);
        assertThat(staleEx.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_webhook_events"), eq(Long.class), eq(9L), eq("EVT-900")))
                .thenReturn(List.of(77L));
        ResponseStatusException dupEx = catchThrowableOfType(
                () -> service.handleInboundWebhook(9L, freshSig, freshTs, "EVT-900", payload),
                ResponseStatusException.class);
        assertThat(dupEx.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_webhook_events"), eq(Long.class), eq(9L), eq("EVT-900")))
                .thenReturn(List.of());
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(941L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(941L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 941L, "status", "SYNCED"));

        Map<String, Object> okRun = service.handleInboundWebhook(9L, freshSig, freshTs, "EVT-900", payload);
        assertThat(okRun.get("status")).isEqualTo("SYNCED");
        verify(jdbc).update(contains("INSERT INTO manacommunity.education_edusys_webhook_events"),
                eq(55L), eq(9L), eq(7L), eq("EVT-900"), eq("EDUSYS_ATTENDANCE_PULSE"), anyString(), eq(941L));
    }

    @Test
    void livePushRetriesTransientErrorsAndWritesDeadLetters() {
        when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                .thenReturn("ADMIN");

        RestTemplate mockRt = mock(RestTemplate.class);
        EducationEduSysService retryService = new EducationEduSysService(jdbc, new ObjectMapper(), fieldEncryption) {
            @Override
            protected InetAddress[] resolveHostAddresses(String host) {
                return new InetAddress[]{publicExampleIp()};
            }
            @Override
            protected RestTemplate createRestTemplate() {
                return mockRt;
            }
            @Override
            protected void sleepRetryBackoff(int attempt) {
                // no-op in unit tests
            }
        };
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu",
                        "sync_mode", "LIVE", "status", "CONNECTED", "endpoints_verified", true,
                        "api_key_enc", fieldEncryption.encrypt("k-live")
                )));
        when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L), eq(100), eq(0)))
                .thenReturn(List.of(Map.of("id", 101L, "admission_number", "A-101", "given_name", "Riya")));
        when(mockRt.postForEntity(any(), any(), eq(String.class)))
                .thenReturn(ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("busy"));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(942L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(942L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 942L, "status", "FAILED", "records_failed", 1));

        Map<String, Object> failedRun = retryService.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "entityScope", "STUDENTS", "dryRun", false));
        assertThat(failedRun.get("status")).isEqualTo("FAILED");
        verify(mockRt, times(3)).postForEntity(any(), any(), eq(String.class));
        verify(jdbc).update(contains("INSERT INTO manacommunity.education_edusys_dead_letters"),
                eq(55L), eq(9L), eq(7L), eq(942L), eq("STUDENT"), eq(101L), anyString(), contains("HTTP 503"), eq(2));
    }

    @Test
    void liveHttpRoundTripOverTcpSendsRealHeadersRetries503AndReconcilesAcks() throws Exception {
        java.util.List<String> authHeaders = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.List<String> tenantHeaders = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.List<String> postedBodies = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.atomic.AtomicInteger syncAttempts = new java.util.concurrent.atomic.AtomicInteger(0);

        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/vendor/health", exchange -> {
            authHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
            tenantHeaders.add(exchange.getRequestHeaders().getFirst("X-EduSys-Tenant"));
            byte[] ok = "{\"healthy\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, ok.length);
            try (var os = exchange.getResponseBody()) { os.write(ok); }
        });
        server.createContext("/vendor/sync", exchange -> {
            authHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
            tenantHeaders.add(exchange.getRequestHeaders().getFirst("X-EduSys-Tenant"));
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            postedBodies.add(reqBody);
            int attempt = syncAttempts.incrementAndGet();
            if (attempt == 1) {
                byte[] err = "temporary unavailable".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(503, err.length);
                try (var os = exchange.getResponseBody()) { os.write(err); }
                return;
            }
            byte[] ack = "{\"acknowledgements\":[{\"localId\":101,\"externalId\":\"LIVE-EXT-101\",\"status\":\"SUCCESS\"}]}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, ack.length);
            try (var os = exchange.getResponseBody()) { os.write(ack); }
        });
        server.start();

        try {
            EducationEduSysService tcpService = new EducationEduSysService(jdbc, new ObjectMapper(), fieldEncryption) {
                @Override
                protected InetAddress[] resolveHostAddresses(String host) {
                    return new InetAddress[]{publicExampleIp()};
                }
                @Override
                protected java.net.URI resolveLiveCallUri(String baseUrl, String path) {
                    return java.net.URI.create("http://127.0.0.1:" + port + path);
                }
                @Override
                protected void sleepRetryBackoff(int attempt) {
                    // fast unit-test backoff
                }
            };

            when(jdbc.queryForObject(contains("education_institution_members"), eq(String.class), eq(9L), eq(7L), eq(1L)))
                    .thenReturn("ADMIN");
            when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                    .thenReturn(List.of(Map.ofEntries(
                            Map.entry("id", 55L),
                            Map.entry("institution_id", 9L),
                            Map.entry("community_id", 7L),
                            Map.entry("tenant_code", "DPS-LIVE"),
                            Map.entry("base_url", "https://edusys.example.edu"),
                            Map.entry("sync_mode", "LIVE"),
                            Map.entry("endpoints_verified", true),
                            Map.entry("health_path", "/vendor/health"),
                            Map.entry("sync_path", "/vendor/sync"),
                            Map.entry("api_key_enc", fieldEncryption.encrypt("real-secret-token")),
                            Map.entry("enabled_scopes", "STUDENTS")
                    )));

            Map<String, Object> healthRes = tcpService.testConnection(admin, 9L);
            assertThat(healthRes.get("connected")).isEqualTo(true);

            when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L), eq(100), eq(0)))
                    .thenReturn(List.of(Map.of("id", 101L, "admission_number", "A-101", "given_name", "Riya")));
            when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                    .thenReturn(990L);
            when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(990L), eq(9L), eq(7L)))
                    .thenReturn(Map.of("id", 990L, "status", "SYNCED", "records_succeeded", 1));

            Map<String, Object> syncRes = tcpService.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "entityScope", "STUDENTS", "dryRun", false));
            assertThat(syncRes.get("status")).isEqualTo("SYNCED");
            assertThat(syncAttempts.get()).isEqualTo(2);
            assertThat(authHeaders).containsOnly("Bearer real-secret-token");
            assertThat(tenantHeaders).containsOnly("DPS-LIVE");
            assertThat(postedBodies).hasSize(2);
            assertThat(postedBodies.get(1)).contains("\"admission_number\":\"A-101\"").contains("\"entityType\":\"STUDENT\"");
            verify(jdbc).update(contains("education_edusys_external_mappings"), eq(55L), eq(9L), eq(7L), eq("STUDENT"), eq(101L), eq("LIVE-EXT-101"));
        } finally {
            server.stop(0);
        }
    }
}
