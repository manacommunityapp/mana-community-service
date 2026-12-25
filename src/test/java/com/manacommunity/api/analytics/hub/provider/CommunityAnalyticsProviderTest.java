package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class CommunityAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private int next = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new CommunityAnalyticsProvider(sql);
    }

    @BeforeEach
    void records() {
        ignoreForeignKeys();
        for (long community : new long[]{COMMUNITY, OTHER_COMMUNITY}) {
            account(community, "VERIFIED", "Owner");
            account(community, "PENDING", "TENANT");
        }
    }

    @Test
    void accountsOfThisSocietyOnly() {
        var report = report("overview");
        assertThat(kpi(report, "active").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "joined").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "awaiting").value()).isEqualByComparingTo("1");
        assertThat(report.charts().get(1).points()).extracting(point -> point.label())
                .containsExactlyInAnyOrder("Owner", "Tenant");
    }

    @Test
    void flatsAreSortedByWhoLivesThere() {
        flat(9401L, COMMUNITY);
        flat(9402L, COMMUNITY);
        flat(9403L, COMMUNITY);
        flat(9404L, OTHER_COMMUNITY);
        member(9401L, "OWNER", "FULL_ACCESS");
        member(9401L, "TENANT", "FULL_ACCESS");
        member(9402L, "OWNER", "FULL_ACCESS");
        member(9402L, "TENANT", "REVOKED");
        member(9404L, "TENANT", "FULL_ACCESS");

        var occupancy = report("occupancy");
        assertThat(kpi(occupancy, "rented").value()).isEqualByComparingTo("1");
        assertThat(kpi(occupancy, "owner").value()).isEqualByComparingTo("1");
        assertThat(kpi(occupancy, "neither").value()).isEqualByComparingTo("1");

        var households = report("households");
        assertThat(kpi(households, "flats").value()).isEqualByComparingTo("3");
        assertThat(kpi(households, "people").value()).isEqualByComparingTo("3");
    }

    @Test
    void movesAndIdentityChecks() {
        move(COMMUNITY, "MOVE_IN", TODAY);
        move(COMMUNITY, "MOVE_OUT", TODAY.minusDays(3));
        move(OTHER_COMMUNITY, "MOVE_IN", TODAY);
        var moves = report("moves");
        assertThat(kpi(moves, "in").value()).isEqualByComparingTo("1");
        assertThat(kpi(moves, "out").value()).isEqualByComparingTo("1");
        assertThat(kpi(moves, "ahead").value()).isEqualByComparingTo("1");
        assertThat(moves.attention()).hasSize(1);

        LocalDateTime now = LocalDateTime.now();
        check(COMMUNITY, "PENDING", now.minusDays(5), null);
        check(COMMUNITY, "VERIFIED", now.minusDays(3), now.minusDays(2));
        check(OTHER_COMMUNITY, "PENDING", now.minusDays(5), null);
        var checks = report("verification");
        assertThat(kpi(checks, "raised").value()).isEqualByComparingTo("2");
        assertThat(kpi(checks, "waiting").value()).isEqualByComparingTo("1");
        assertThat(kpi(checks, "time").value()).isEqualByComparingTo("24");
    }

    private void account(long community, String kyc, String occupancy) {
        int n = next++;
        LocalDateTime now = LocalDateTime.now().minusHours(1);
        jdbc.update("INSERT INTO manacommunity.app_user (full_name, email, phone, password_hash, date_of_birth, gender, role,"
                + " kyc_status, occupancy_status, community_id, is_active, failed_login_attempts, created_at, updated_at)"
                + " VALUES ('Name', ?, ?, 'x', ?, 'OTHER', 'USER', ?, ?, ?, TRUE, 0, ?, ?)",
                "analytics" + n + "@example.test", "90000" + n, LocalDate.of(1990, 1, 1), kyc, occupancy, community, now, now);
    }

    private void flat(long id, long community) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO manacommunity.community_flat (id, community_id, tower_block, flat_number, uds_sqft, share_units,"
                + " verification_status, created_at, updated_at) VALUES (?, ?, 'A', ?, 1000, 1, 'VERIFIED', ?, ?)",
                id, community, "F" + id, now, now);
    }

    private void member(long flat, String type, String access) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO manacommunity.flat_membership (user_id, flat_id, resident_type, is_primary_resident,"
                + " app_access_status, created_at, updated_at) VALUES (?, ?, ?, FALSE, ?, ?, ?)", next++, flat, type, access, now, now);
    }

    private void move(long community, String type, LocalDate day) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO manacommunity.move_slots (community_id, tower_name, slot_date, slot_type, status,"
                + " gate_pass_issued, created_at, updated_at) VALUES (?, 'A', ?, ?, 'APPROVED', FALSE, ?, ?)",
                community, day, type, now, now);
    }

    private void check(long community, String status, LocalDateTime raised, LocalDateTime approved) {
        jdbc.update("INSERT INTO manacommunity.kyc_verification_requests (community_id, resident_id, verification_method, status,"
                + " created_at, verified_at) VALUES (?, 1, 'MANUAL_REVIEW', ?, ?, ?)", community, status, raised, approved);
    }
}
