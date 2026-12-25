package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static com.manacommunity.api.analytics.hub.provider.TestRows.insert;
import static org.assertj.core.api.Assertions.assertThat;

class SecurityAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();

    private long next = 1000;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new SecurityAnalyticsProvider(sql);
    }

    @BeforeEach
    void records() {
        ignoreForeignKeys();
        // Asked at the gate, approved after 2 minutes, and left again after 3 hours.
        long approved = pass(COMMUNITY, "WALK_IN", "CHECKED_OUT", NOW.minusDays(3), NOW.minusDays(3).plusMinutes(5),
                NOW.minusDays(3).plusMinutes(185));
        audit(approved, "CREATED", "Guard (G)", NOW.minusDays(3));
        audit(approved, "RESIDENT_APPROVED", "Resident (R)", NOW.minusDays(3).plusMinutes(2));
        // Asked at the gate and refused after 4 minutes.
        long refused = pass(COMMUNITY, "DELIVERY", "DENIED", NOW.minusDays(2), null, null);
        audit(refused, "CREATED", "Guard (G)", NOW.minusDays(2));
        audit(refused, "DENIED", "Resident (R)", NOW.minusDays(2).plusMinutes(4));
        // Invited by a resident, entered two days ago, never marked as leaving.
        long inside = pass(COMMUNITY, "GUEST", "CHECKED_IN", NOW.minusDays(2), NOW.minusDays(2), null);
        audit(inside, "CREATED", "Resident (R)", NOW.minusDays(2));
        // Entered before the period.
        pass(COMMUNITY, "GUEST", "CHECKED_OUT", NOW.minusDays(40), NOW.minusDays(40), NOW.minusDays(40).plusHours(1));
        long other = pass(OTHER_COMMUNITY, "WALK_IN", "CHECKED_IN", NOW.minusDays(2), NOW.minusDays(2), null);
        audit(other, "CREATED", "Guard (G)", NOW.minusDays(2));
        audit(other, "DENIED", "Resident (R)", NOW.minusDays(1));

        parcel(COMMUNITY, "COLLECTED", NOW.minusDays(5), NOW.minusDays(4));
        parcel(COMMUNITY, "AWAITING_PICKUP", NOW.minusDays(5), null);
        parcel(OTHER_COMMUNITY, "AWAITING_PICKUP", NOW.minusDays(5), null);
        insert(jdbc, "express_delivery_passes", "order_id", "O1", "partner", "ZEPTO", "community_id", COMMUNITY,
                "flat_number", "A1", "rider_name", "Rider", "entry_pass_code", "E1", "barcode_payload", "B1", "leave_at_gate", false, "status", "COMPLETED",
                "valid_from", NOW, "valid_until", NOW, "checked_in_at", NOW.minusDays(1));

        helper(1L, COMMUNITY);
        helper(2L, OTHER_COMMUNITY);
        attendance(1L, TODAY.minusDays(1), "CHECKED_IN", LocalTime.of(8, 0));
        attendance(1L, TODAY.minusDays(1), "CHECKED_OUT", null);
        attendance(1L, TODAY.minusDays(2), "ABSENT", null);
        attendance(2L, TODAY.minusDays(1), "CHECKED_IN", LocalTime.of(8, 0));

        vehicle(COMMUNITY);
        vehicle(OTHER_COMMUNITY);
        alert(COMMUNITY);
        alert(OTHER_COMMUNITY);
    }

    @Test
    void visitorsOfThisSocietyOnly() {
        AnalyticsReport report = report("visitors");

        assertThat(kpi(report, "entries").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "entries").previous()).isEqualByComparingTo("1");
        assertThat(kpi(report, "exits").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "refused").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "inside").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).singleElement()
                .satisfies(item -> assertThat(item.key()).isEqualTo("missing-exits"));
        assertThat(report.charts().get(0).points().stream().map(p -> p.values().get(0)).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("2");
    }

    @Test
    void approvalsLeaveOutInvitedVisitors() {
        AnalyticsReport report = report("approvals");

        assertThat(kpi(report, "requests").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "answered").value()).isEqualByComparingTo("100");
        assertThat(kpi(report, "answer-time").value().doubleValue()).isBetween(2.99, 3.01);
        assertThat(kpi(report, "refused").value()).isEqualByComparingTo("1");
        assertThat(report.charts().get(0).points()).extracting(AnalyticsReport.Point::label)
                .containsExactlyInAnyOrder("Approved", "Refused");
        assertThat(report.charts().get(2).points()).hasSize(24);
    }

    @Test
    void missingExitsShowNoNames() {
        AnalyticsReport report = report("exits");

        assertThat(kpi(report, "recorded").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "stay").value().doubleValue()).isBetween(2.99, 3.01);
        assertThat(report.tables().get(0).rows()).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("type", "GUEST").doesNotContainValue("Visitor");
            assertThat(((Number) row.get("hours")).doubleValue()).isBetween(47.9, 48.1);
        });
    }

    @Test
    void deliveriesAndParcels() {
        AnalyticsReport report = report("deliveries");

        assertThat(kpi(report, "couriers").value()).isEqualByComparingTo("0");
        assertThat(kpi(report, "app-orders").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "received").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "collection-time").value()).isEqualByComparingTo("24");
        assertThat(kpi(report, "waiting").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L);
    }

    @Test
    void domesticStaffCountOnceADay() {
        AnalyticsReport report = report("domestic-help");

        assertThat(kpi(report, "active").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "days").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "absences").value()).isEqualByComparingTo("1");
        assertThat(report.charts().get(2).points().get(8).values().get(0)).isEqualByComparingTo("1");
    }

    @Test
    void trafficByGate() {
        AnalyticsReport report = report("gates");

        assertThat(kpi(report, "vehicles").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "alerts").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("open-alerts");
        assertThat(report.tables().get(0).rows()).hasSize(2).first().satisfies(row -> {
            assertThat(row).containsEntry("gate", "Main");
            assertThat(((Number) row.get("entered")).intValue()).isEqualTo(2);
            assertThat(((Number) row.get("vehicles")).intValue()).isEqualTo(1);
        });
    }

    private long pass(long community, String type, String status, LocalDateTime created, LocalDateTime in, LocalDateTime out) {
        long id = next++;
        insert(jdbc, "visitor_pass", "id", id, "version", 0L, "pass_code", "P" + id, "visitor_name", "Visitor", "pass_type", type,
                "status", status, "otp_attempts", 0, "resident_id", 1L, "community_id", community, "created_at", created,
                "updated_at", created, "checked_in_at", in, "checked_out_at", out, "gate_in", "Main", "gate_out", out == null ? null : "Rear");
        return id;
    }

    private void audit(long pass, String action, String by, LocalDateTime at) {
        insert(jdbc, "visitor_audit_log", "visitor_pass_id", pass, "action", action, "performed_by", by, "timestamp", at);
    }

    private void parcel(long community, String status, LocalDateTime received, LocalDateTime collected) {
        insert(jdbc, "parcel_record", "community_id", community, "flat_no", "A1", "status", status, "created_at", received,
                "collected_at", collected);
    }

    private void helper(long id, long community) {
        insert(jdbc, "domestic_staff", "id", id, "community_id", community, "name", "Helper", "role", "COOK", "verified", true,
                "police_verified", true, "aadhaar_on_file", false, "rating", 0.0, "review_count", 0, "status", "ACTIVE",
                "created_at", NOW.minusDays(60));
    }

    private void attendance(long staff, LocalDate date, String status, LocalTime in) {
        insert(jdbc, "staff_attendance", "staff_id", staff, "date", date, "status", status, "check_in_time", in, "check_in_gate", "Main",
                "created_at", date.atTime(8, 0));
    }

    private void vehicle(long community) {
        insert(jdbc, "utility_vehicle_entry", "community_id", community, "vehicle_type", "WATER_TANKER", "vehicle_number", "KA01",
                "gate", "Main", "entered_at", NOW.minusDays(1));
    }

    private void alert(long community) {
        insert(jdbc, "security_alert", "community_id", community, "gate_id", "Main", "alert_status", "OPEN", "created_at", NOW.minusDays(1));
    }
}
