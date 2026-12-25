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

import java.math.BigDecimal;
import java.util.List;

/** Parking: slots in use, visitor vehicles, wrong parking, number plates read at the gate, and electric charging. */
@Component
@RequiredArgsConstructor
public class ParkingAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "parking", "Parking", "Mobility", "Slots, visitor parking, wrong parking, number plates and charging",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_PARKING),
            List.of(PermissionConstants.MANAGE_PARKING),
            List.of(
                    new Page("slots", "Slots", "Slots in use and vehicles registered"),
                    new Page("visitors", "Visitor parking", "Vehicles parked, how long for, and overstays"),
                    new Page("violations", "Wrong parking", "Vehicles reported as wrongly parked"),
                    new Page("plates", "Number plates", "What the gate cameras read and did"),
                    new Page("charging", "Electric charging", "Charging sessions, energy and chargers")));

    private static final String SLOTS = " FROM manacommunity.parking_slot s WHERE s.community_id = :communityId ";
    private static final String VEHICLES = " FROM manacommunity.resident_vehicle v WHERE v.community_id = :communityId"
            + " AND v.status = 'ACTIVE' ";
    private static final String STAYS = " FROM manacommunity.parking_session p WHERE p.community_id = :communityId ";
    private static final String ARRIVED = STAYS + "AND p.entry_time >= :from AND p.entry_time < :to ";
    private static final String DEPARTED = STAYS + "AND p.exit_time >= :from AND p.exit_time < :to ";
    private static final String BOOKINGS = " FROM manacommunity.parking_slot_booking b WHERE b.community_id = :communityId"
            + " AND b.booking_date >= :from AND b.booking_date < :to ";
    private static final String BAY_STAYS = " FROM manacommunity.parking_bookings b WHERE b.community_id = :communityId"
            + " AND b.check_in_time >= :from AND b.check_in_time < :to ";
    private static final String WRONG = BAY_STAYS + "AND b.wrong_park_detected = TRUE ";
    private static final String READS = " FROM manacommunity.anpr_gate_event e WHERE e.community_id = :communityId"
            + " AND e.created_at >= :from AND e.created_at < :to ";
    /** Two charging systems are in use, each with its own chargers and sessions. Queued requests have not started. */
    private static final String SESSIONS = """
            \sFROM (SELECT x.started_at, x.ended_at, CAST(x.total_kwh AS NUMERIC(14, 3)) AS kwh, x.total_cost AS cost
                   FROM manacommunity.ev_charging_session x WHERE x.community_id = :communityId
                   UNION ALL
                   SELECT CAST(y.start_time AS TIMESTAMP), CAST(y.end_time AS TIMESTAMP), CAST(y.energy_kwh AS NUMERIC(14, 3)),
                          y.total_amount
                   FROM manacommunity.ev_charging_sessions y WHERE y.community_id = :communityId AND y.start_time IS NOT NULL) c\s""";
    private static final String STARTED = SESSIONS + "WHERE c.started_at >= :from AND c.started_at < :to ";
    private static final String FINISHED = SESSIONS + "WHERE c.ended_at >= :from AND c.ended_at < :to ";
    private static final String CHARGERS = """
            \sFROM (SELECT CAST(x.status AS VARCHAR(30)) AS status FROM manacommunity.ev_charger x WHERE x.community_id = :communityId
                   UNION ALL
                   SELECT CAST(y.status AS VARCHAR(30)) FROM manacommunity.ev_chargers y WHERE y.community_id = :communityId) k\s""";
    private static final String LINK = "/parking";
    private static final String PLATES_LINK = "/parking/anpr";
    private static final String CHARGING_LINK = "/parking/ev-charging";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "slots" -> slots(query, report);
            case "visitors" -> visitors(query, report);
            case "violations" -> violations(query, report);
            case "plates" -> plates(query, report);
            case "charging" -> charging(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void slots(AnalyticsQuery query, AnalyticsReport.Builder report) {
        BigDecimal total = sql.number(query, "SELECT COUNT(*)" + SLOTS);
        BigDecimal assigned = sql.number(query, "SELECT COUNT(*)" + SLOTS + "AND s.status = 'OCCUPIED'");
        report.kpi("total", "Slots", Unit.COUNT, total, LINK)
                .kpi("assigned", "Slots assigned", Unit.PERCENT, AnalyticsSql.percent(assigned, total), LINK)
                .kpi("free", "Slots free", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + SLOTS + "AND s.status = 'AVAILABLE'"), LINK)
                .kpi("vehicles", "Vehicles registered", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + VEHICLES), LINK)
                .kpi("without-slot", "Vehicles without a slot", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + VEHICLES + "AND v.parking_slot_id IS NULL"), LINK)
                .chart("status", "Slots by status", ChartType.DONUT, Unit.COUNT, "Slots",
                        sql.points(query, "SELECT s.status, COUNT(*)" + SLOTS + "GROUP BY s.status ORDER BY 2 DESC"))
                .chart("vehicle-types", "Vehicles by type", ChartType.BAR, Unit.COUNT, "Vehicles",
                        sql.points(query, "SELECT v.vehicle_type, COUNT(*)" + VEHICLES + "GROUP BY v.vehicle_type ORDER BY 2 DESC"))
                .chart("registered", "New vehicles registered", ChartType.LINE, Unit.COUNT, "Vehicles",
                        sql.trend(query, "SELECT CAST(v.created_at AS DATE), COUNT(*)" + VEHICLES
                                + "AND v.created_at >= :from AND v.created_at < :to GROUP BY CAST(v.created_at AS DATE)"))
                .table("zones", "Slots by zone",
                        List.of(Column.text("zone", "Zone"), new Column("slots", "Slots", Unit.COUNT),
                                new Column("assigned", "Assigned", Unit.COUNT), new Column("free", "Free", Unit.COUNT)),
                        sql.rows(query, "SELECT COALESCE(s.zone, 'Not set') AS zone, COUNT(*) AS slots,"
                                + " SUM(CASE WHEN s.status = 'OCCUPIED' THEN 1 ELSE 0 END) AS assigned,"
                                + " SUM(CASE WHEN s.status = 'AVAILABLE' THEN 1 ELSE 0 END) AS free" + SLOTS
                                + "GROUP BY COALESCE(s.zone, 'Not set') ORDER BY slots DESC LIMIT 100"))
                .note("Slots show the position now; only new vehicles follow the chosen dates.");
    }

    private void visitors(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("arrived", "Vehicles parked", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + ARRIVED), Better.NEITHER, LINK)
                .kpi("stay", "Average stay", Unit.HOURS,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (p.exit_time - p.entry_time)) / 3600.0)" + DEPARTED), Better.NEITHER, null)
                .kpi("now", "Parked now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + STAYS + "AND p.exit_time IS NULL"), LINK)
                .kpi("overstays", "Overstays", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ARRIVED + "AND p.overstay_flag = TRUE"), Better.DOWN, LINK)
                .kpi("bookings", "Guest slots booked", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + BOOKINGS + "AND b.status <> 'CANCELLED'"), Better.NEITHER, LINK)
                .attention("overstaying", "Vehicles parked now that have overstayed",
                        sql.number(query, "SELECT COUNT(*)" + STAYS + "AND p.exit_time IS NULL AND p.overstay_flag = TRUE"), Severity.WARNING, LINK)
                .chart("trend", "Vehicles arriving and leaving", ChartType.LINE, Unit.COUNT, List.of("Arrived", "Left"),
                        sql.trend(query,
                                "SELECT CAST(p.entry_time AS DATE), COUNT(*)" + ARRIVED + "GROUP BY CAST(p.entry_time AS DATE)",
                                "SELECT CAST(p.exit_time AS DATE), COUNT(*)" + DEPARTED + "GROUP BY CAST(p.exit_time AS DATE)"))
                .chart("types", "Vehicles parked by type", ChartType.BAR, Unit.COUNT, "Vehicles",
                        sql.points(query, "SELECT p.session_type, COUNT(*)" + ARRIVED + "GROUP BY p.session_type ORDER BY 2 DESC"))
                .chart("booking-hours", "Start time of guest bookings", ChartType.BAR, Unit.COUNT, "Bookings",
                        HourOfDay.points(sql, query, "SELECT EXTRACT(HOUR FROM b.start_time), COUNT(*)" + BOOKINGS
                                + "AND b.status <> 'CANCELLED' GROUP BY EXTRACT(HOUR FROM b.start_time)"))
                .note("An overstay is counted once the overstay check has been run for the vehicle.");
    }

    private void violations(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change stays = sql.change(query, "SELECT COUNT(*)" + BAY_STAYS);
        AnalyticsSql.Change wrong = sql.change(query, "SELECT COUNT(*)" + WRONG);
        report.kpi("wrong", "Wrongly parked", Unit.COUNT, wrong, Better.DOWN, LINK)
                .kpi("share", "Share of visitor stays", Unit.PERCENT, AnalyticsSql.percent(wrong, stays), Better.DOWN, null)
                .kpi("stays", "Visitor stays in marked bays", Unit.COUNT, stays, Better.NEITHER, LINK)
                .chart("trend", "Wrongly parked, by arrival date", ChartType.LINE, Unit.COUNT, "Vehicles",
                        sql.trend(query, "SELECT CAST(b.check_in_time AS DATE), COUNT(*)" + WRONG + "GROUP BY CAST(b.check_in_time AS DATE)"))
                .chart("types", "Reason reported", ChartType.BAR, Unit.COUNT, "Vehicles",
                        sql.points(query, "SELECT b.violation_type, COUNT(*)" + WRONG + "GROUP BY b.violation_type ORDER BY 2 DESC LIMIT 10"))
                .chart("levels", "Where, by level", ChartType.BAR, Unit.COUNT, "Vehicles",
                        sql.points(query, "SELECT b.assigned_basement, COUNT(*)" + WRONG + "GROUP BY b.assigned_basement ORDER BY 2 DESC LIMIT 10"))
                .note("A report is kept only when the vehicle has a visitor stay in progress. Reports about residents' vehicles, "
                        + "and fines, are not recorded.");
    }

    private void plates(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change reads = sql.change(query, "SELECT COUNT(*)" + READS);
        AnalyticsSql.Change opened = sql.change(query, "SELECT COUNT(*)" + READS + "AND e.barrier_action = 'OPEN'");
        report.kpi("reads", "Vehicles read", Unit.COUNT, reads, Better.NEITHER, PLATES_LINK)
                .kpi("opened", "Barrier opened", Unit.PERCENT, AnalyticsSql.percent(opened, reads), Better.UP, PLATES_LINK)
                .kpi("held", "Held for a guard", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + READS + "AND e.barrier_action = 'HOLD'"), Better.DOWN, PLATES_LINK)
                .kpi("denied", "Turned away", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + READS + "AND e.barrier_action = 'DENY'"), Better.NEITHER, PLATES_LINK)
                .chart("trend", "Vehicles read and held", ChartType.LINE, Unit.COUNT, List.of("Read", "Held"),
                        sql.trend(query,
                                "SELECT CAST(e.created_at AS DATE), COUNT(*)" + READS + "GROUP BY CAST(e.created_at AS DATE)",
                                "SELECT CAST(e.created_at AS DATE), COUNT(*)" + READS
                                        + "AND e.barrier_action = 'HOLD' GROUP BY CAST(e.created_at AS DATE)"))
                .chart("matches", "Who the vehicles belong to", ChartType.DONUT, Unit.COUNT, "Vehicles",
                        sql.points(query, "SELECT o.owner, COUNT(*) FROM (SELECT CASE"
                                + " WHEN e.matched_vehicle_id IS NOT NULL THEN 'Resident'"
                                + " WHEN e.matched_visitor_pass_id IS NOT NULL THEN 'Visitor with a pass'"
                                + " ELSE 'Other or unknown' END AS owner" + READS + ") o GROUP BY o.owner ORDER BY 2 DESC"))
                .chart("hours", "Vehicles read by hour", ChartType.BAR, Unit.COUNT, "Vehicles",
                        HourOfDay.points(sql, query, "SELECT EXTRACT(HOUR FROM e.created_at), COUNT(*)" + READS
                                + "GROUP BY EXTRACT(HOUR FROM e.created_at)"))
                .table("gates", "Gate cameras",
                        List.of(Column.text("gate", "Gate"), new Column("reads", "Read", Unit.COUNT), new Column("opened", "Opened", Unit.COUNT),
                                new Column("held", "Held", Unit.COUNT), new Column("denied", "Turned away", Unit.COUNT)),
                        sql.rows(query, "SELECT e.gate_id AS gate, COUNT(*) AS reads,"
                                + " SUM(CASE WHEN e.barrier_action = 'OPEN' THEN 1 ELSE 0 END) AS opened,"
                                + " SUM(CASE WHEN e.barrier_action = 'HOLD' THEN 1 ELSE 0 END) AS held,"
                                + " SUM(CASE WHEN e.barrier_action = 'DENY' THEN 1 ELSE 0 END) AS denied" + READS
                                + "GROUP BY e.gate_id ORDER BY reads DESC LIMIT 50"))
                .note("When a guard changes what the barrier did, only the guard's choice is kept.");
    }

    private void charging(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("sessions", "Charging sessions", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + STARTED), Better.UP, CHARGING_LINK)
                .kpi("energy", "Energy used (kWh)", Unit.COUNT, sql.change(query, "SELECT COALESCE(SUM(c.kwh), 0)" + FINISHED), Better.NEITHER, null)
                .kpi("billed", "Charged to residents", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(c.cost), 0)" + FINISHED), Better.UP, CHARGING_LINK)
                .kpi("length", "Average session", Unit.HOURS,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (c.ended_at - c.started_at)) / 3600.0)" + FINISHED), Better.NEITHER, null)
                .kpi("active", "Charging now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + SESSIONS + "WHERE c.ended_at IS NULL"), CHARGING_LINK)
                .kpi("queue", "Waiting for a charger", Unit.COUNT, sql.number(query, "SELECT COUNT(*)"
                        + " FROM manacommunity.ev_charging_sessions y WHERE y.community_id = :communityId AND y.status = 'QUEUED'"), CHARGING_LINK)
                .attention("faults", "Chargers with a fault or offline",
                        sql.number(query, "SELECT COUNT(*)" + CHARGERS + "WHERE k.status IN ('FAULT', 'OFFLINE')"), Severity.WARNING, CHARGING_LINK)
                .chart("trend", "Sessions started", ChartType.LINE, Unit.COUNT, "Sessions",
                        sql.trend(query, "SELECT CAST(c.started_at AS DATE), COUNT(*)" + STARTED + "GROUP BY CAST(c.started_at AS DATE)"))
                .chart("hours", "When charging starts", ChartType.BAR, Unit.COUNT, "Sessions",
                        HourOfDay.points(sql, query, "SELECT EXTRACT(HOUR FROM c.started_at), COUNT(*)" + STARTED
                                + "GROUP BY EXTRACT(HOUR FROM c.started_at)"))
                .chart("chargers", "Chargers by status", ChartType.DONUT, Unit.COUNT, "Chargers",
                        sql.points(query, "SELECT k.status, COUNT(*)" + CHARGERS + "GROUP BY k.status ORDER BY 2 DESC"))
                .note("Energy and charges are counted when a session ends.");
    }
}
