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

    @BeforeEach
    void setUp() {
        fieldEncryption = new FieldEncryptionService("0123456789abcdef0123456789abcdef", null);
        service = new EducationEduSysService(jdbc, new ObjectMapper(), fieldEncryption);
        admin = new UserPrincipal(1L, "principal@school.mana", "pw",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), null, 7L);
    }

    @Test
    void testConnectionInSandboxModeUpdatesStatusToConnected() {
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
        assertThat(result.get("connected")).isEqualTo(true);
        assertThat(result.get("status")).isEqualTo("CONNECTED");
        assertThat(result.get("syncMode")).isEqualTo("DRY_RUN");
        verify(jdbc).update(contains("UPDATE manacommunity.education_edusys_connectors"),
                eq("CONNECTED"), isNull(), eq(9L), eq(7L));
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
                .thenReturn(Map.of("id", 888L, "status", "DRY_RUN_READY", "records_processed", 5, "dry_run", true));

        Map<String, Object> run = service.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "dryRun", true));
        assertThat(run.get("status")).isEqualTo("DRY_RUN_READY");
        assertThat(run.get("records_processed")).isEqualTo(5);

        ArgumentCaptor<Object[]> insertArgs = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), insertArgs.capture());
        Object[] args = insertArgs.getValue();
        assertThat(args[7]).isEqualTo(5);
        assertThat(args[8]).isEqualTo(5);
        assertThat(args[9]).isEqualTo(0);
        assertThat(String.valueOf(args[10]))
                .contains("\"attendanceRecordsCount\":2")
                .contains("\"examMarksCount\":1")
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
                        "sync_mode", "LIVE", "api_key_enc", apiKeyEnc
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

        EducationEduSysService spyService = spy(service);
        RestTemplate mockRt = mock(RestTemplate.class);
        doReturn(mockRt).when(spyService).createRestTemplate();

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
        when(jdbc.queryForList(contains("SELECT webhook_secret_enc, webhook_secret FROM manacommunity.education_edusys_connectors"),
                eq(55L), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of("webhook_secret_enc", encryptedSecret)));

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
        when(jdbc.queryForList(contains("SELECT id, api_key_hash, api_key_masked, api_key_enc"), eq(9L), eq(7L)))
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
                        "sync_mode", "LIVE", "auth_scheme", "BEARER", "auth_header_name", "Authorization"
                )));
        ResponseStatusException noCred = catchThrowableOfType(
                () -> liveService.testConnection(admin, 9L), ResponseStatusException.class);
        assertThat(noCred.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        String encKey = fieldEncryption.encrypt("edusys-live-key-123");
        when(jdbc.queryForList(contains("FROM manacommunity.education_edusys_connectors"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 55L, "institution_id", 9L, "community_id", 7L,
                        "tenant_code", "DPS-09", "base_url", "https://edusys.example.edu",
                        "sync_mode", "LIVE", "api_key_enc", encKey,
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
                        "sync_mode", "LIVE", "api_key_enc", encKey,
                        "auth_scheme", "API_KEY_HEADER", "auth_header_name", "X-EduSys-Api-Key"
                )));
        when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L))).thenReturn(List.of());
        when(jdbc.queryForList(contains("FROM manacommunity.education_fee_invoices"), eq(9L), eq(7L))).thenReturn(List.of());
        when(jdbc.queryForObject(contains("FROM manacommunity.education_attendance_records"), eq(Integer.class), eq(9L), eq(7L))).thenReturn(0);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_exam_marks"), eq(Integer.class), eq(9L), eq(7L))).thenReturn(0);
        when(mockRt.postForEntity(any(), any(), eq(String.class)))
                .thenReturn(org.springframework.http.ResponseEntity.ok("{\"synced\":true}"));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(912L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(912L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 912L, "status", "SUCCESS"));

        Map<String, Object> syncRes = liveService.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "dryRun", false));
        assertThat(syncRes.get("status")).isEqualTo("SUCCESS");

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
}
