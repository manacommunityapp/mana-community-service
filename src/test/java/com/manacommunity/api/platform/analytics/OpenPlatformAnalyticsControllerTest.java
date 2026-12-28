package com.manacommunity.api.platform.analytics;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("OpenPlatformAnalyticsController funnel summary tests")
class OpenPlatformAnalyticsControllerTest {

    @Test
    @DisplayName("Returns aggregate non-PII counts across standalone vs linked users and gracefully defaults missing tables to 0")
    void getFunnelSummary_aggregatesAndHandlesMissingTable() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.app_user", Long.class)).thenReturn(120L);
        when(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.app_user WHERE community_id IS NULL", Long.class)).thenReturn(45L);
        when(jdbc.queryForObject(contains("search_index"), eq(Long.class))).thenReturn(310L);
        when(jdbc.queryForObject(contains("user_address"), eq(Long.class))).thenThrow(new RuntimeException("relation missing"));
        when(jdbc.queryForObject(contains("is_external = TRUE AND status = 'JOINED'"), eq(Long.class))).thenReturn(22L);
        when(jdbc.queryForObject(contains("HOLD_PENDING_PAYMENT"), eq(Long.class))).thenReturn(3L);
        when(jdbc.queryForObject(contains("social_circle_member"), eq(Long.class))).thenReturn(18L);
        when(jdbc.queryForObject(contains("visibility_tier = 'PUBLIC'"), eq(Long.class))).thenReturn(9L);
        when(jdbc.queryForObject(contains("is_promoted = TRUE"), eq(Long.class))).thenReturn(4L);

        OpenPlatformAnalyticsController controller = new OpenPlatformAnalyticsController(jdbc);
        Map<String, Object> body = controller.getFunnelSummary().getBody();
        assertNotNull(body);

        Map<?, ?> users = (Map<?, ?>) body.get("users");
        assertEquals(120L, users.get("total"));
        assertEquals(45L, users.get("standaloneNonResidents"));
        assertEquals(75L, users.get("linkedResidents"));

        Map<?, ?> discovery = (Map<?, ?>) body.get("discovery");
        assertEquals(310L, discovery.get("publicSearchListings"));
        assertEquals(9L, discovery.get("publicResourcePolicies"));
        assertEquals(4L, discovery.get("promotedResourcePolicies"));

        Map<?, ?> engagement = (Map<?, ?>) body.get("engagement");
        assertEquals(0L, engagement.get("savedPersonalAddresses"));
        assertEquals(22L, engagement.get("openPlayExternalJoined"));
        assertEquals(3L, engagement.get("openPlayActivePaymentHolds"));
        assertEquals(18L, engagement.get("externalCircleMemberships"));
        assertNotNull(body.get("generatedAt"));
    }
}
