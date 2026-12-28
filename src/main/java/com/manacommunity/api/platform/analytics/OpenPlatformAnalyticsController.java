package com.manacommunity.api.platform.analytics;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Open User Platform Phase 9 conversion-funnel summary (SUPER_ADMIN only, strictly
 * aggregate non-PII counts across standalone vs linked users, public discovery,
 * Open Play external participation, personal addresses, and visibility policies).
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/admin/open-platform")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class OpenPlatformAnalyticsController {

    private final JdbcTemplate jdbc;

    @GetMapping("/funnel")
    public ResponseEntity<Map<String, Object>> getFunnelSummary() {
        long totalUsers = safeCount("SELECT COUNT(*) FROM manacommunity.app_user");
        long standaloneUsers = safeCount("SELECT COUNT(*) FROM manacommunity.app_user WHERE community_id IS NULL");
        long linkedResidents = Math.max(0L, totalUsers - standaloneUsers);

        long publicListings = safeCount("SELECT COUNT(*) FROM manacommunity.search_index WHERE visibility = 'PUBLIC' AND is_active = TRUE");
        long savedAddresses = safeCount("SELECT COUNT(*) FROM manacommunity.user_address");
        long openPlayExternal = safeCount("SELECT COUNT(*) FROM manacommunity.open_play_participant WHERE is_external = TRUE AND status = 'JOINED'");
        long openPlayActiveHolds = safeCount("SELECT COUNT(*) FROM manacommunity.open_play_participant WHERE status = 'HOLD_PENDING_PAYMENT'");
        long externalCircles = safeCount("SELECT COUNT(*) FROM manacommunity.social_circle_member WHERE is_external = TRUE AND status = 'ACTIVE'");
        long publicPolicies = safeCount("SELECT COUNT(*) FROM manacommunity.resource_access_policy WHERE visibility_tier = 'PUBLIC'");
        long promotedPolicies = safeCount("SELECT COUNT(*) FROM manacommunity.resource_access_policy WHERE is_promoted = TRUE");

        Map<String, Object> users = new LinkedHashMap<>();
        users.put("total", totalUsers);
        users.put("standaloneNonResidents", standaloneUsers);
        users.put("linkedResidents", linkedResidents);

        Map<String, Object> discovery = new LinkedHashMap<>();
        discovery.put("publicSearchListings", publicListings);
        discovery.put("publicResourcePolicies", publicPolicies);
        discovery.put("promotedResourcePolicies", promotedPolicies);

        Map<String, Object> engagement = new LinkedHashMap<>();
        engagement.put("savedPersonalAddresses", savedAddresses);
        engagement.put("openPlayExternalJoined", openPlayExternal);
        engagement.put("openPlayActivePaymentHolds", openPlayActiveHolds);
        engagement.put("externalCircleMemberships", externalCircles);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("users", users);
        body.put("discovery", discovery);
        body.put("engagement", engagement);
        body.put("generatedAt", Instant.now().toString());
        return ResponseEntity.ok(body);
    }

    private long safeCount(String sql) {
        try {
            Long value = jdbc.queryForObject(sql, Long.class);
            return value != null ? value : 0L;
        } catch (Exception ex) {
            log.debug("Open-platform funnel count skipped for query [{}]: {}", sql, ex.getMessage());
            return 0L;
        }
    }
}
