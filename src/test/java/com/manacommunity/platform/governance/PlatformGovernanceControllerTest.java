package com.manacommunity.platform.governance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlatformGovernanceControllerTest {

    @Test
    @DisplayName("Two-person approval rule blocks requester from approving or rejecting own change request")
    void testTwoPersonRule() {
        assertTrue(PlatformGovernanceController.isSelfApproval("superadmin@mana.app", "superadmin@mana.app"));
        assertTrue(PlatformGovernanceController.isSelfApproval("Admin@Mana.app", "admin@mana.app"));
        assertFalse(PlatformGovernanceController.isSelfApproval("alice@mana.app", "bob@mana.app"));
    }

    @Test
    @DisplayName("Unmigrated governance tables return honest available=false responses")
    void testUnavailableTablesReturnHonestEmptyResponse() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenThrow(new RuntimeException("relation does not exist"));

        PlatformGovernanceController controller = new PlatformGovernanceController(
                jdbc, new MockEnvironment(), Optional.empty());

        var jobs = controller.listJobExecutions().getBody();
        assertNotNull(jobs);
        assertFalse(jobs.available());
        assertTrue(jobs.items().isEmpty());

        var backups = controller.listBackups().getBody();
        assertNotNull(backups);
        assertFalse(backups.available());

        var runtime = controller.getApplicationRuntimeInfo().getBody();
        assertNotNull(runtime);
        assertEquals("unknown", runtime.get("commit"));
        assertNotNull(runtime.get("javaVersion"));
    }

    @Test
    @DisplayName("Payment ops summary returns unavailable cleanly when payment_order cannot be queried")
    void testPaymentOpsUnavailableFallback() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenThrow(new RuntimeException("missing table"));

        PlatformGovernanceController controller = new PlatformGovernanceController(
                jdbc, new MockEnvironment(), Optional.empty());

        Map<String, Object> res = controller.getPaymentOpsSummary().getBody();
        assertNotNull(res);
        assertEquals(false, res.get("available"));
        assertEquals(List.of(), res.get("attentionOrders"));
    }

    @Test
    @DisplayName("Manual job retry only permits FAILED idempotent jobs")
    void testIsRetryAllowed() {
        assertTrue(PlatformGovernanceController.isRetryAllowed("FAILED", true));
        assertFalse(PlatformGovernanceController.isRetryAllowed("FAILED", false));
        assertFalse(PlatformGovernanceController.isRetryAllowed("SUCCESS", true));
        assertFalse(PlatformGovernanceController.isRetryAllowed("RUNNING", true));
    }
}
