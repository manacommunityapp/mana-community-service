package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;

import static com.manacommunity.api.analytics.hub.provider.TestRows.insert;
import static org.assertj.core.api.Assertions.assertThat;

class ParkingAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private static final OffsetDateTime NOW_HERE = OffsetDateTime.now();

    private int next;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new ParkingAnalyticsProvider(sql);
    }

    @BeforeEach
    void records() {
        ignoreForeignKeys();
        slot(COMMUNITY, "OCCUPIED");
        slot(COMMUNITY, "AVAILABLE");
        slot(OTHER_COMMUNITY, "OCCUPIED");
        vehicle(COMMUNITY, 1L);
        vehicle(COMMUNITY, null);
        vehicle(OTHER_COMMUNITY, null);

        stay(COMMUNITY, NOW_HERE.minusDays(3), NOW_HERE.minusDays(3).plusHours(2), false);
        stay(COMMUNITY, NOW_HERE.minusDays(2), null, true);
        stay(OTHER_COMMUNITY, NOW_HERE.minusDays(2), null, true);
        booking(COMMUNITY, "CONFIRMED");
        booking(COMMUNITY, "CANCELLED");
        booking(OTHER_COMMUNITY, "CONFIRMED");

        bayStay(COMMUNITY, false);
        bayStay(COMMUNITY, true);
        bayStay(OTHER_COMMUNITY, true);

        read(COMMUNITY, "OPEN", 1L);
        read(COMMUNITY, "HOLD", null);
        read(OTHER_COMMUNITY, "HOLD", null);

        insert(jdbc, "ev_charging_session", "community_id", COMMUNITY, "charger_id", 1L, "resident_id", 1L, "started_at", NOW.minusDays(2),
                "ended_at", NOW.minusDays(2).plusHours(1), "start_meter_kwh", 0.0, "total_kwh", 5.5, "total_cost", 60, "status", "COMPLETED");
        insert(jdbc, "ev_charging_session", "community_id", OTHER_COMMUNITY, "charger_id", 1L, "resident_id", 1L, "started_at",
                NOW.minusDays(2), "start_meter_kwh", 0.0, "status", "ACTIVE");
        queueSession(COMMUNITY, "COMPLETED", NOW_HERE.minusDays(1), NOW_HERE.minusDays(1).plusHours(3), 4.5, 40);
        queueSession(COMMUNITY, "QUEUED", null, null, 0, 0);
        queueSession(OTHER_COMMUNITY, "COMPLETED", NOW_HERE.minusDays(1), NOW_HERE, 9, 90);
        insert(jdbc, "ev_charger", "community_id", COMMUNITY, "parking_slot_id", 1L, "device_id", "D1", "status", "FAULT",
                "connector_type", "TYPE_2", "max_kw_rating", 7,
                "created_at", NOW, "updated_at", NOW);
        insert(jdbc, "ev_chargers", "community_id", COMMUNITY, "charger_code", "C1", "power_kw", 7, "status", "AVAILABLE",
                "created_at", NOW);
        insert(jdbc, "ev_chargers", "community_id", OTHER_COMMUNITY, "charger_code", "C2", "power_kw", 7, "status", "AVAILABLE",
                "created_at", NOW);
    }

    @Test
    void slotsOfThisSocietyOnly() {
        AnalyticsReport report = report("slots");

        assertThat(kpi(report, "total").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "assigned").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "vehicles").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "without-slot").value()).isEqualByComparingTo("1");
        assertThat(report.tables().get(0).rows()).hasSize(1);
    }

    @Test
    void visitorParking() {
        AnalyticsReport report = report("visitors");

        assertThat(kpi(report, "arrived").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "stay").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "now").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "overstays").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "bookings").value()).isEqualByComparingTo("1");
        assertThat(report.charts().get(2).points().get(18).values().get(0)).isEqualByComparingTo("1");
    }

    @Test
    void wrongParkingAndPlates() {
        assertThat(kpi(report("violations"), "wrong").value()).isEqualByComparingTo("1");
        assertThat(kpi(report("violations"), "share").value()).isEqualByComparingTo("50");

        AnalyticsReport plates = report("plates");
        assertThat(kpi(plates, "reads").value()).isEqualByComparingTo("2");
        assertThat(kpi(plates, "opened").value()).isEqualByComparingTo("50");
        assertThat(kpi(plates, "held").value()).isEqualByComparingTo("1");
        assertThat(plates.charts().get(1).points()).extracting(AnalyticsReport.Point::label)
                .containsExactlyInAnyOrder("Resident", "Other or unknown");
    }

    @Test
    void chargingAddsBothSystems() {
        AnalyticsReport report = report("charging");

        assertThat(kpi(report, "sessions").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "energy").value()).isEqualByComparingTo("10");
        assertThat(kpi(report, "billed").value()).isEqualByComparingTo("100");
        assertThat(kpi(report, "length").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "active").value()).isEqualByComparingTo("0");
        assertThat(kpi(report, "queue").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L);
        assertThat(report.charts().get(2).points()).hasSize(2);
    }

    private void slot(long community, String status) {
        insert(jdbc, "parking_slot", "community_id", community, "slot_number", "S" + next++, "zone", "North", "slot_type", "OPEN",
                "status", status, "created_at", NOW, "updated_at", NOW);
    }

    private void vehicle(long community, Long slot) {
        insert(jdbc, "resident_vehicle", "community_id", community, "owner_id", 1L, "vehicle_type", "CAR", "number_plate", "KA" + next++,
                "parking_slot_id", slot, "gate_whitelisted", false, "is_primary", false, "status", "ACTIVE", "created_at", NOW.minusDays(1),
                "updated_at", NOW);
    }

    private void stay(long community, OffsetDateTime in, OffsetDateTime out, boolean overstay) {
        insert(jdbc, "parking_session", "community_id", community, "vehicle_number", "KA01", "entry_time", in, "exit_time", out,
                "session_type", "VISITOR", "overstay_flag", overstay, "created_at", in);
    }

    private void booking(long community, String status) {
        insert(jdbc, "parking_slot_booking", "community_id", community, "booked_by", 1L, "booking_date", TODAY.minusDays(1),
                "start_time", LocalTime.of(18, 0), "end_time", LocalTime.of(20, 0), "status", status, "created_at", NOW_HERE);
    }

    private void bayStay(long community, boolean wrong) {
        insert(jdbc, "parking_bookings", "community_id", community, "bay_id", 1L, "vehicle_number", "KA01", "vehicle_type", "CAR",
                "host_flat", "A1", "booking_type", "VISITOR", "status", wrong ? "VIOLATION" : "ACTIVE", "check_in_time",
                NOW_HERE.minusDays(1), "wrong_park_detected", wrong, "violation_type", wrong ? "WRONG_SLOT" : null,
                "created_at", NOW);
    }

    private void read(long community, String action, Long vehicle) {
        insert(jdbc, "anpr_gate_event", "community_id", community, "gate_id", "Main", "direction", "ENTRY", "barrier_action", action,
                "matched_vehicle_id", vehicle, "created_at", NOW.minusDays(1));
    }

    private void queueSession(long community, String status, OffsetDateTime start, OffsetDateTime end, double kwh, int amount) {
        insert(jdbc, "ev_charging_sessions", "community_id", community, "charger_id", 1L, "flat_number", "A1", "user_id", 1L,
                "vehicle_number", "KA01", "status", status, "start_time", start, "end_time", end, "energy_kwh", kwh, "total_amount", amount,
                "created_at", NOW);
    }
}
