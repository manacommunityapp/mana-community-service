package com.manacommunity.api.education;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.education.service.EducationEduSysService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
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
    private UserPrincipal admin;

    @BeforeEach
    void setUp() {
        service = new EducationEduSysService(jdbc, new ObjectMapper());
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
        when(jdbc.queryForList(contains("FROM manacommunity.education_students"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of("id", 101L, "admission_number", "A-101", "given_name", "Riya")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_fee_invoices"), eq(9L), eq(7L)))
                .thenReturn(List.of(Map.of("id", 201L, "student_id", 101L, "net_amount", 5000, "paid_amount", 0)));
        when(jdbc.queryForObject(contains("FROM manacommunity.education_attendance_records"), eq(Integer.class), eq(9L), eq(7L)))
                .thenReturn(14);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_exam_marks"), eq(Integer.class), eq(9L), eq(7L)))
                .thenReturn(6);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(888L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(888L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 888L, "status", "DRY_RUN_READY", "records_processed", 22, "dry_run", true));

        Map<String, Object> run = service.runSync(admin, 9L, Map.of("direction", "EXPORT_TO_EDUSYS", "dryRun", true));
        assertThat(run.get("status")).isEqualTo("DRY_RUN_READY");
        assertThat(run.get("records_processed")).isEqualTo(22);
    }

    @Test
    void inboundWebhookEnforcesHmacSignatureAndLogsVerifiedRun() {
        String secret = "super-edusys-secret-key";
        String payload = "{\"eventType\":\"EDUSYS_ATTENDANCE_PULSE\",\"recordsCount\":4}";
        String validSig = EducationEduSysService.hmacSha256Hex(payload, secret);

        when(jdbc.queryForList(contains("education_edusys_connector_lookup"), eq(9L)))
                .thenReturn(List.of(Map.of(
                        "connector_id", 55L,
                        "community_id", 7L,
                        "webhook_secret", secret
                )));

        ResponseStatusException badSig = catchThrowableOfType(
                () -> service.handleInboundWebhook(9L, "sha256=deadbeef", payload),
                ResponseStatusException.class);
        assertThat(badSig.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        when(jdbc.queryForObject(contains("set_config"), eq(String.class), eq("7"))).thenReturn("7");
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_edusys_sync_runs"), eq(Long.class), any(Object[].class)))
                .thenReturn(901L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_edusys_sync_runs"), eq(901L), eq(9L), eq(7L)))
                .thenReturn(Map.of("id", 901L, "direction", "WEBHOOK_INGEST", "status", "SUCCESS", "records_succeeded", 4));

        Map<String, Object> accepted = service.handleInboundWebhook(9L, "sha256=" + validSig, payload);
        assertThat(accepted.get("direction")).isEqualTo("WEBHOOK_INGEST");
        assertThat(accepted.get("status")).isEqualTo("SUCCESS");
    }
}
