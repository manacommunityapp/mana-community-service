package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsModule;
import com.manacommunity.api.analytics.hub.AnalyticsModule.Page;
import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Better;
import com.manacommunity.api.analytics.hub.AnalyticsReport.ChartType;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Column;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Severity;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Unit;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.constants.PermissionConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** Smart meters and connected equipment: what is used, what is billed, and what has stopped reporting. */
@Component
@RequiredArgsConstructor
public class UtilitiesAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "utilities", "Utilities and devices", "Operations", "Smart meters, usage, prepaid balances, sensors and devices",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_IOT_MGMT, ModuleConstants.MODULE_COMMUNITY_MGMT),
            List.of(PermissionConstants.VIEW_ADMIN, PermissionConstants.MANAGE_MAINTENANCE),
            List.of(
                    new Page("meters", "Meters", "Meters installed, reporting and needing a visit"),
                    new Page("usage", "Usage", "Electricity, water and gas used and billed"),
                    new Page("prepaid", "Prepaid", "Prepaid balances and disconnections"),
                    new Page("sensors", "Sensors", "Sensor alerts and sensors gone quiet"),
                    new Page("devices", "Devices", "Which devices are online and the commands sent")));

    private static final String METERS = " FROM manacommunity.smart_meters m WHERE m.community_id = :communityId ";
    private static final String REPORTING = "AND m.last_telemetry_time >= LOCALTIMESTAMP - INTERVAL '1' DAY ";
    private static final String QUIET =
            "AND (m.last_telemetry_time IS NULL OR m.last_telemetry_time < LOCALTIMESTAMP - INTERVAL '1' DAY) ";
    private static final String READINGS = " FROM manacommunity.meter_telemetry_readings r"
            + " JOIN manacommunity.smart_meters m ON m.id = r.meter_id WHERE m.community_id = :communityId"
            + " AND r.created_at >= :from AND r.created_at < :to ";
    private static final String ELECTRICITY = READINGS + "AND m.meter_type = 'ELECTRICITY_METER' ";
    private static final String WATER = READINGS + "AND m.meter_type = 'WATER_METER' ";
    private static final String GAS = READINGS + "AND m.meter_type = 'GAS_METER' ";
    private static final String BILLS =
            " FROM manacommunity.meter_billing_cycle_summaries s WHERE s.community_id = :communityId ";

    private static final String PREPAID =
            " FROM manacommunity.prepaid_meter_accounts p WHERE p.community_id = :communityId AND p.active = TRUE ";

    private static final String SENSORS =
            " FROM manacommunity.iot_sensors s WHERE s.community_id = :communityId AND s.is_active = TRUE ";
    private static final String ALERTS = " FROM manacommunity.sensor_anomaly_events e"
            + " JOIN manacommunity.iot_sensors s ON s.id = e.sensor_id WHERE e.community_id = :communityId ";
    private static final String ALERTS_RAISED = ALERTS + "AND e.detected_at >= :from AND e.detected_at < :to ";
    private static final String ALERTS_RESOLVED = ALERTS + "AND e.resolved_at >= :from AND e.resolved_at < :to ";
    private static final String ALERTS_OPEN = ALERTS + "AND e.resolved_at IS NULL ";

    private static final String GATEWAYS =
            " FROM manacommunity.edge_gateway_devices g WHERE g.community_id = :communityId ";
    private static final String COMMANDS = " FROM manacommunity.device_control_log c"
            + " JOIN manacommunity.smart_devices d ON d.id = c.device_id WHERE c.community_id = :communityId"
            + " AND c.occurred_at >= :from AND c.occurred_at < :to ";

    private static final String METERS_LINK = "/iot/meters";
    private static final String EDGE_LINK = "/iot/edge";
    private static final String SENSORS_LINK = "/ops/iot";
    private static final String DEVICES_LINK = "/ops/devices";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "meters" -> meters(query, report);
            case "usage" -> usage(query, report);
            case "prepaid" -> prepaid(query, report);
            case "sensors" -> sensors(query, report);
            case "devices" -> devices(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void meters(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("meters", "Smart meters", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + METERS), METERS_LINK)
                .kpi("reporting", "Reported in the last 24 hours", Unit.PERCENT,
                        AnalyticsSql.percent(sql.number(query, "SELECT COUNT(*)" + METERS + REPORTING),
                                sql.number(query, "SELECT COUNT(*)" + METERS)), METERS_LINK)
                .kpi("readings", "Readings received", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + READINGS), Better.UP, METERS_LINK)
                .kpi("tamper-readings", "Readings that showed tampering", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + READINGS + "AND r.tamper_flag = TRUE"), Better.DOWN, METERS_LINK)
                .attention("tampered", "Meters that may have been tampered with",
                        sql.number(query, "SELECT COUNT(*)" + METERS + "AND m.status = 'TAMPERED'"), Severity.CRITICAL, METERS_LINK)
                .attention("leaks", "Meters showing a leak",
                        sql.number(query, "SELECT COUNT(*)" + METERS + "AND m.leak_detected = TRUE"), Severity.CRITICAL, METERS_LINK)
                .attention("faulty", "Meters reporting a fault",
                        sql.number(query, "SELECT COUNT(*)" + METERS + "AND m.status = 'FAULT'"), Severity.WARNING, METERS_LINK)
                .attention("quiet", "Meters with no reading for 24 hours",
                        sql.number(query, "SELECT COUNT(*)" + METERS + QUIET), Severity.WARNING, METERS_LINK)
                .attention("battery", "Meters with less than 20% battery",
                        sql.number(query, "SELECT COUNT(*)" + METERS + "AND m.battery_level < 20"), Severity.WARNING, METERS_LINK)
                .chart("readings-trend", "Readings received", ChartType.LINE, Unit.COUNT, "Readings",
                        sql.trend(query, byDay("r.created_at", "COUNT(*)", READINGS)))
                .chart("types", "Meters by type", ChartType.DONUT, Unit.COUNT, "Meters",
                        sql.points(query, "SELECT m.meter_type, COUNT(*)" + METERS + "GROUP BY m.meter_type ORDER BY 2 DESC"))
                .chart("status", "Meters by status", ChartType.BAR, Unit.COUNT, "Meters",
                        sql.points(query, "SELECT m.status, COUNT(*)" + METERS + "GROUP BY m.status ORDER BY 2 DESC"))
                .table("visit", "Meters to check",
                        List.of(Column.text("meter", "Meter"), Column.text("block", "Block"), Column.text("unit", "Unit"),
                                Column.text("kind", "Type"), Column.text("status", "Status"),
                                Column.text("last_day", "Last reading")),
                        sql.rows(query, "SELECT m.meter_serial_number AS meter, m.block_name AS block, m.unit_number AS unit,"
                                + " m.meter_type AS kind, m.status AS status, CAST(m.last_telemetry_time AS DATE) AS last_day"
                                + METERS + "AND (m.status <> 'ACTIVE' OR m.leak_detected = TRUE OR m.battery_level < 20"
                                + " OR m.last_telemetry_time IS NULL"
                                + " OR m.last_telemetry_time < LOCALTIMESTAMP - INTERVAL '1' DAY)"
                                + " ORDER BY m.last_telemetry_time NULLS FIRST LIMIT 100"));
    }

    private void usage(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String used = "SELECT COALESCE(SUM(r.delta_consumption), 0)";
        report.kpi("electricity", "Electricity used (units)", Unit.COUNT, sql.change(query, used + ELECTRICITY), Better.DOWN, METERS_LINK)
                .kpi("water", "Water used (units)", Unit.COUNT, sql.change(query, used + WATER), Better.DOWN, METERS_LINK)
                .kpi("gas", "Gas used (units)", Unit.COUNT, sql.change(query, used + GAS), Better.DOWN, METERS_LINK)
                .attention("unbilled", "Monthly meter readings not yet billed",
                        sql.number(query, "SELECT COUNT(*)" + BILLS + "AND s.billing_status = 'PENDING_SYNC'"),
                        Severity.WARNING, METERS_LINK)
                .chart("electricity-trend", "Electricity used", ChartType.LINE, Unit.COUNT, "Units",
                        sql.trend(query, byDay("r.created_at", "SUM(r.delta_consumption)", ELECTRICITY)))
                .chart("water-trend", "Water used", ChartType.LINE, Unit.COUNT, "Units",
                        sql.trend(query, byDay("r.created_at", "SUM(r.delta_consumption)", WATER)))
                .chart("electricity-blocks", "Electricity by block", ChartType.BAR, Unit.COUNT, "Units",
                        sql.points(query, "SELECT m.block_name, SUM(r.delta_consumption)" + ELECTRICITY
                                + "GROUP BY m.block_name ORDER BY 2 DESC LIMIT 10"))
                .chart("water-blocks", "Water by block", ChartType.BAR, Unit.COUNT, "Units",
                        sql.points(query, "SELECT m.block_name, SUM(r.delta_consumption)" + WATER
                                + "GROUP BY m.block_name ORDER BY 2 DESC LIMIT 10"))
                .table("months", "Billed by month",
                        List.of(Column.text("period", "Month"), Column.text("kind", "Type"), new Column("meters", "Meters", Unit.COUNT),
                                new Column("units", "Units", Unit.COUNT), new Column("amount", "Amount", Unit.CURRENCY)),
                        sql.rows(query, "SELECT s.billing_month AS period, s.meter_type AS kind, COUNT(*) AS meters,"
                                + " SUM(s.total_units_consumed) AS units, SUM(s.slab_amount) AS amount" + BILLS
                                + "GROUP BY s.billing_month, s.meter_type ORDER BY s.billing_month DESC, s.meter_type LIMIT 36"))
                .note("Units are those of each meter. Readings count on the day they were received.")
                .note("The table by month shows the latest months, whatever period is chosen.");
    }

    private void prepaid(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String low = "AND p.balance <= p.low_balance_threshold ";
        report.kpi("accounts", "Prepaid meters", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + PREPAID), EDGE_LINK)
                .kpi("balance", "Total balance", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(p.balance), 0)" + PREPAID), EDGE_LINK)
                .kpi("low", "On a low balance", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + PREPAID + low), EDGE_LINK)
                .kpi("disconnected", "Disconnected now", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + PREPAID + "AND p.is_disconnected = TRUE"), EDGE_LINK)
                .attention("cut-off", "Homes disconnected for want of balance",
                        sql.number(query, "SELECT COUNT(*)" + PREPAID + "AND p.is_disconnected = TRUE"), Severity.CRITICAL, EDGE_LINK)
                .chart("balances", "Balances", ChartType.BAR, Unit.COUNT, "Meters",
                        sql.points(query, "SELECT x.state, COUNT(*) FROM (SELECT CASE"
                                + " WHEN p.balance <= 0 THEN 'Nothing left'"
                                + " WHEN p.balance <= p.low_balance_threshold THEN 'Low'"
                                + " ELSE 'Enough' END AS state" + PREPAID + ") x GROUP BY x.state ORDER BY 2 DESC"))
                .table("top-up", "Meters that need a top-up",
                        List.of(Column.text("unit", "Unit"), new Column("balance", "Balance", Unit.CURRENCY),
                                Column.text("disconnected", "Supply"), Column.text("last_day", "Last used")),
                        sql.rows(query, "SELECT p.unit_number AS unit, p.balance AS balance,"
                                + " CASE WHEN p.is_disconnected = TRUE THEN 'Disconnected' ELSE 'On' END AS disconnected,"
                                + " CAST(p.last_deduction_at AS DATE) AS last_day" + PREPAID + low
                                + "ORDER BY p.balance LIMIT 100"))
                .note("Balances are as they stand now, whatever period is chosen.");
    }

    private void sensors(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String quiet = SENSORS + "AND (s.last_reading_at IS NULL OR s.last_reading_at < LOCALTIMESTAMP - INTERVAL '1' DAY) ";
        report.kpi("sensors", "Active sensors", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + SENSORS), SENSORS_LINK)
                .kpi("alerts", "Alerts raised", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ALERTS_RAISED), Better.DOWN, SENSORS_LINK)
                .kpi("open", "Alerts open now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + ALERTS_OPEN), SENSORS_LINK)
                .kpi("resolve-time", "Average time to resolve an alert", Unit.HOURS,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (e.resolved_at - e.detected_at)) / 3600.0)"
                                + ALERTS_RESOLVED), Better.DOWN, null)
                .attention("critical", "Critical sensor alerts still open",
                        sql.number(query, "SELECT COUNT(*)" + ALERTS_OPEN + "AND e.severity = 'CRITICAL'"),
                        Severity.CRITICAL, SENSORS_LINK)
                .attention("quiet", "Sensors with no reading for 24 hours", sql.number(query, "SELECT COUNT(*)" + quiet),
                        Severity.WARNING, SENSORS_LINK)
                .chart("trend", "Alerts raised and resolved", ChartType.LINE, Unit.COUNT, List.of("Raised", "Resolved"),
                        sql.trend(query, byDay("e.detected_at", "COUNT(*)", ALERTS_RAISED),
                                byDay("e.resolved_at", "COUNT(*)", ALERTS_RESOLVED)))
                .chart("kinds", "Alerts by kind", ChartType.BAR, Unit.COUNT, "Alerts",
                        sql.points(query, "SELECT e.event_type, COUNT(*)" + ALERTS_RAISED
                                + "GROUP BY e.event_type ORDER BY 2 DESC LIMIT 10"))
                .chart("severity", "Alerts by severity", ChartType.DONUT, Unit.COUNT, "Alerts",
                        sql.points(query, "SELECT e.severity, COUNT(*)" + ALERTS_RAISED + "GROUP BY e.severity ORDER BY 2 DESC"))
                .chart("sensor-types", "Active sensors by type", ChartType.BAR, Unit.COUNT, "Sensors",
                        sql.points(query, "SELECT s.sensor_type, COUNT(*)" + SENSORS + "GROUP BY s.sensor_type ORDER BY 2 DESC"))
                .table("noisy", "Sensors with the most alerts",
                        List.of(Column.text("sensor", "Sensor"), Column.text("location", "Location"),
                                new Column("alerts", "Alerts", Unit.COUNT), new Column("unresolved", "Still open", Unit.COUNT)),
                        sql.rows(query, "SELECT s.sensor_name AS sensor, s.location AS location, COUNT(*) AS alerts,"
                                + " SUM(CASE WHEN e.resolved_at IS NULL THEN 1 ELSE 0 END) AS unresolved" + ALERTS_RAISED
                                + "GROUP BY s.id, s.sensor_name, s.location ORDER BY alerts DESC LIMIT 25"));
    }

    private void devices(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("gateways", "Gateways", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + GATEWAYS), EDGE_LINK)
                .kpi("online", "Gateways online now", Unit.PERCENT,
                        AnalyticsSql.percent(sql.number(query, "SELECT COUNT(*)" + GATEWAYS + "AND g.is_online = TRUE"),
                                sql.number(query, "SELECT COUNT(*)" + GATEWAYS)), EDGE_LINK)
                .kpi("response", "Average gateway delay, last 7 days (ms)", Unit.COUNT,
                        sql.number(query, "SELECT ROUND(AVG(CAST(h.latency_ms AS NUMERIC(12, 2))), 0)"
                                + " FROM manacommunity.device_heartbeat_logs h WHERE h.community_id = :communityId"
                                + " AND h.received_at >= LOCALTIMESTAMP - INTERVAL '7' DAY"), null)
                .kpi("devices", "Smart devices", Unit.COUNT, sql.number(query, "SELECT COUNT(*)"
                        + " FROM manacommunity.smart_devices d WHERE d.community_id = :communityId"), DEVICES_LINK)
                .kpi("commands", "Commands sent to devices", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + COMMANDS), Better.NEITHER, DEVICES_LINK)
                .kpi("commands-failed", "Commands that failed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + COMMANDS + "AND c.result = 'FAILED'"), Better.DOWN, DEVICES_LINK)
                .attention("offline", "Gateways offline now",
                        sql.number(query, "SELECT COUNT(*)" + GATEWAYS + "AND g.is_online = FALSE"), Severity.CRITICAL, EDGE_LINK)
                .attention("pending", "Registered devices waiting for approval",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.community_device v"
                                + " WHERE v.community_id = :communityId AND v.status = 'PENDING'"), Severity.WARNING, null)
                .chart("commands-trend", "Commands sent to devices", ChartType.LINE, Unit.COUNT, "Commands",
                        sql.trend(query, byDay("c.occurred_at", "COUNT(*)", COMMANDS)))
                .chart("results", "Result of commands", ChartType.DONUT, Unit.COUNT, "Commands",
                        sql.points(query, "SELECT c.result, COUNT(*)" + COMMANDS + "GROUP BY c.result ORDER BY 2 DESC"))
                .chart("command-types", "Commands by device type", ChartType.BAR, Unit.COUNT, "Commands",
                        sql.points(query, "SELECT d.device_type, COUNT(*)" + COMMANDS + "GROUP BY d.device_type ORDER BY 2 DESC"))
                .table("offline-gateways", "Gateways offline",
                        List.of(Column.text("location", "Location"), Column.text("kind", "Type"),
                                new Column("hours", "Offline for", Unit.HOURS)),
                        sql.rows(query, "SELECT g.location AS location, g.device_type AS kind,"
                                + " ROUND(EXTRACT(EPOCH FROM (LOCALTIMESTAMP - g.offline_since)) / 3600.0, 1) AS hours" + GATEWAYS
                                + "AND g.is_online = FALSE ORDER BY g.offline_since LIMIT 50"));
    }

    private static String byDay(String time, String figure, String from) {
        return "SELECT CAST(" + time + " AS DATE), " + figure + from + "GROUP BY CAST(" + time + " AS DATE)";
    }
}
