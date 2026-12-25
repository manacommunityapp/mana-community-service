package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class UtilitiesAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new UtilitiesAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void metersShowWhichReportAndWhichNeedAVisit() {
        meter(1L, COMMUNITY, "WATER_METER", "ACTIVE", false, NOW.minusHours(2));
        meter(2L, COMMUNITY, "ELECTRICITY_METER", "TAMPERED", false, NOW.minusHours(2));
        meter(3L, COMMUNITY, "WATER_METER", "ACTIVE", true, NOW.minusDays(3));
        meter(4L, COMMUNITY, "WATER_METER", "ACTIVE", false, null);
        meter(5L, OTHER_COMMUNITY, "WATER_METER", "TAMPERED", true, null);
        reading(1L, NOW.minusHours(2), "10");
        reading(5L, NOW.minusHours(2), "10");

        AnalyticsReport report = report("meters");

        assertThat(kpi(report, "meters").value()).isEqualByComparingTo("4");
        assertThat(kpi(report, "reporting").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "readings").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key, AnalyticsReport.Attention::count)
                .containsExactly(tuple("tampered", 1L),
                        tuple("leaks", 1L), tuple("quiet", 2L));
        assertThat(report.tables().get(0).rows()).extracting(row -> row.get("meter")).containsExactly("M-4", "M-3", "M-2");
    }

    @Test
    void usageAddsEachTypeOfMeterApart() {
        meter(1L, COMMUNITY, "WATER_METER", "ACTIVE", false, NOW);
        meter(2L, COMMUNITY, "ELECTRICITY_METER", "ACTIVE", false, NOW);
        meter(3L, OTHER_COMMUNITY, "ELECTRICITY_METER", "ACTIVE", false, NOW);
        reading(1L, NOW.minusDays(1), "12.5");
        reading(1L, NOW.minusDays(35), "20");
        reading(2L, NOW.minusDays(1), "7");
        reading(3L, NOW.minusDays(1), "99");
        bill(1L, COMMUNITY, "WATER_METER", "BILLED_IN_CFBOS");
        bill(2L, COMMUNITY, "ELECTRICITY_METER", "PENDING_SYNC");
        bill(3L, OTHER_COMMUNITY, "ELECTRICITY_METER", "PENDING_SYNC");

        AnalyticsReport report = report("usage");

        assertThat(kpi(report, "water").value()).isEqualByComparingTo("12.5");
        assertThat(kpi(report, "water").previous()).isEqualByComparingTo("20");
        assertThat(kpi(report, "electricity").value()).isEqualByComparingTo("7");
        assertThat(kpi(report, "gas").value()).isEqualByComparingTo("0");
        assertThat(report.attention()).singleElement().satisfies(unbilled -> assertThat(unbilled.count()).isEqualTo(1));
        assertThat(report.tables().get(0).rows()).hasSize(2);
    }

    @Test
    void prepaidFindsAccountsToTopUp() {
        prepaid(1L, COMMUNITY, "500", false, true);
        prepaid(2L, COMMUNITY, "50", false, true);
        prepaid(3L, COMMUNITY, "-10", true, true);
        prepaid(4L, COMMUNITY, "0", true, false);
        prepaid(5L, OTHER_COMMUNITY, "0", true, true);

        AnalyticsReport report = report("prepaid");

        assertThat(kpi(report, "accounts").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "balance").value()).isEqualByComparingTo("540");
        assertThat(kpi(report, "low").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "disconnected").value()).isEqualByComparingTo("1");
        assertThat(report.tables().get(0).rows()).extracting(row -> row.get("unit")).containsExactly("U-3", "U-2");
    }

    @Test
    void sensorsCountAlertsAndTimeToResolve() {
        sensor(1L, COMMUNITY, true, NOW.minusHours(1));
        sensor(2L, COMMUNITY, true, NOW.minusDays(4));
        sensor(3L, COMMUNITY, false, null);
        sensor(4L, OTHER_COMMUNITY, true, null);
        alert(1L, COMMUNITY, "CRITICAL", NOW.minusDays(1), null);
        alert(1L, COMMUNITY, "WARNING", NOW.minusDays(3), NOW.minusDays(3).plusHours(4));
        alert(4L, OTHER_COMMUNITY, "CRITICAL", NOW.minusDays(1), null);

        AnalyticsReport report = report("sensors");

        assertThat(kpi(report, "sensors").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "alerts").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "open").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "resolve-time").value()).isEqualByComparingTo("4");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("critical", "quiet");
    }

    @Test
    void devicesShowWhatIsOfflineAndWhichCommandsFailed() {
        gateway(COMMUNITY, "G1", true, null);
        gateway(COMMUNITY, "G2", false, NOW.minusHours(5));
        gateway(OTHER_COMMUNITY, "G3", false, NOW.minusHours(5));
        for (long community : new long[]{COMMUNITY, OTHER_COMMUNITY}) {
            jdbc.update("INSERT INTO manacommunity.smart_devices (accessible_by, id, community_id, device_name,"
                + " device_type, location, is_online,"
                    + " rtc_drift_seconds, created_at) VALUES ('ADMIN', ?, ?, 'Main door', 'SMART_LOCK', 'Lobby', TRUE, 0, ?)",
                    community, community, NOW);
            jdbc.update("INSERT INTO manacommunity.device_control_log (device_id, community_id, action, actor_id, actor_role,"
                    + " result, occurred_at) VALUES (?, ?, 'UNLOCK', 1, 'ADMIN', 'FAILED', ?)", community, community, NOW.minusDays(1));
        }

        AnalyticsReport report = report("devices");

        assertThat(kpi(report, "gateways").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "online").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "devices").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "commands").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "commands-failed").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("offline");
        assertThat(report.tables().get(0).rows()).singleElement()
                .satisfies(row -> assertThat(((Number) row.get("hours")).doubleValue()).isEqualTo(5.0));
    }

    private void meter(long id, long community, String type, String status, boolean leak, LocalDateTime lastReading) {
        jdbc.update("INSERT INTO manacommunity.smart_meters (protocol, id, community_id, meter_serial_number, meter_type,"
                + " status,"
                + " leak_detected, last_telemetry_time, battery_level, pulse_multiplier, last_reading, last_pulse_count,"
                + " installed_at, created_at, updated_at) VALUES ('MQTT', ?, ?, ?, ?, ?, ?, ?, 100, 1, 0, 0, ?, ?, ?)",
                id, community, "M-" + id, type, status, leak, lastReading, NOW, NOW, NOW);
    }

    private void reading(long meter, LocalDateTime received, String units) {
        jdbc.update("INSERT INTO manacommunity.meter_telemetry_readings (meter_id, timestamp, raw_pulse_count,"
                + " cumulative_consumption, delta_consumption, tamper_flag, created_at)"
                + " VALUES (?, ?, 1, 0, CAST(? AS NUMERIC(12, 4)), FALSE, ?)", meter, received, units, received);
    }

    private void bill(long meter, long community, String type, String status) {
        jdbc.update("INSERT INTO manacommunity.meter_billing_cycle_summaries (meter_id, community_id, unit_number, meter_type,"
                + " billing_month, start_reading, end_reading, total_units_consumed, slab_amount, billing_status, created_at,"
                + " updated_at) VALUES (?, ?, 'U-1', ?, '2026-01', 0, 10, 10, 80, ?, ?, ?)", meter, community, type, status, NOW, NOW);
    }

    private void prepaid(long id, long community, String balance, boolean disconnected, boolean active) {
        jdbc.update("INSERT INTO manacommunity.prepaid_meter_accounts (active_tariff_source, dg_rate_per_unit,"
                + " low_balance_alert_sent, last_sequence_number, created_at, "
                + "id, meter_id, community_id, unit_number, balance,"
                + " low_balance_threshold, rate_per_unit, total_consumed, is_disconnected, active, version)"
                + " VALUES ('GRID', 20, FALSE, 0, CURRENT_TIMESTAMP, "
                + "?, ?, ?, ?, CAST(? AS NUMERIC(12, 4)), 100, 8, 0, ?, ?, 0)",
                id, id, community, "U-" + id, balance, disconnected, active);
    }

    private void sensor(long id, long community, boolean active, LocalDateTime lastReading) {
        jdbc.update("INSERT INTO manacommunity.iot_sensors (id, community_id, sensor_name, sensor_type, location,"
                + " polling_interval_seconds, is_active, last_reading_at, created_at) VALUES (?, ?, 'S', 'SMOKE',"
                + " 'Lobby', 300, ?, ?, ?)",
                id, community, active, lastReading, NOW);
    }

    private void alert(long sensor, long community, String severity, LocalDateTime detected, LocalDateTime resolved) {
        jdbc.update("INSERT INTO manacommunity.sensor_anomaly_events (sensor_id, community_id, event_type, severity,"
                + " detected_at,"
                + " resolved_at) VALUES (?, ?, 'THRESHOLD_HIGH', ?, ?, ?)", sensor, community, severity, detected, resolved);
    }

    private void gateway(long community, String serial, boolean online, LocalDateTime offlineSince) {
        jdbc.update("INSERT INTO manacommunity.edge_gateway_devices (heartbeat_interval_seconds, consecutive_misses,"
                + " created_at, "
                + "community_id, serial_number, device_type, location, is_online,"
                + " offline_since) VALUES (60, 0, CURRENT_TIMESTAMP, "
                + "?, ?, 'GATEWAY', 'Gate', ?, ?)", community, serial, online, offlineSince);
    }
}
