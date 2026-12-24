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

/** The gate: visitors, approvals, missing exits, deliveries and parcels, domestic help, and traffic by gate. */
@Component
@RequiredArgsConstructor
public class SecurityAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "security", "Gate and visitors", "Security", "Visitors, deliveries, domestic help and traffic at each gate",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_VISITORS),
            List.of(PermissionConstants.MANAGE_GATE),
            List.of(
                    new Page("visitors", "Visitors", "Entries, exits and refusals"),
                    new Page("approvals", "Approvals", "How quickly residents answer the gate"),
                    new Page("exits", "Missing exits", "Visitors who entered and were not marked as leaving"),
                    new Page("deliveries", "Deliveries", "Couriers, app orders and parcels waiting at the gate"),
                    new Page("domestic-help", "Domestic help", "Attendance marked for domestic staff"),
                    new Page("gates", "Gate traffic", "Which gates and hours are busiest")));

    private static final String PASSES = " FROM manacommunity.visitor_pass p WHERE p.community_id = :communityId ";
    private static final String ENTERED = PASSES + "AND p.checked_in_at >= :from AND p.checked_in_at < :to ";
    private static final String LEFT = PASSES + "AND p.checked_out_at >= :from AND p.checked_out_at < :to ";
    private static final String INSIDE = PASSES + "AND p.status = 'CHECKED_IN' ";
    private static final String INSIDE_TOO_LONG = INSIDE + "AND p.checked_in_at < LOCALTIMESTAMP - INTERVAL '1' DAY ";
    private static final String REFUSED = " FROM manacommunity.visitor_audit_log l"
            + " JOIN manacommunity.visitor_pass p ON p.id = l.visitor_pass_id"
            + " WHERE p.community_id = :communityId AND l.action IN ('REJECTED', 'DENIED')"
            + " AND l.timestamp >= :from AND l.timestamp < :to ";
    /** Passes a guard made at the gate, which wait for the resident's answer; the audit log has the time of it. */
    private static final String REQUESTS = """
            \sFROM (SELECT p.id, p.created_at, p.checked_in_at, p.status, MIN(d.timestamp) AS decided_at,
                          MAX(CASE WHEN d.action IN ('REJECTED', 'DENIED') THEN 1 ELSE 0 END) AS refused,
                          MAX(CASE WHEN d.action = 'LEAVE_AT_GATE' THEN 1 ELSE 0 END) AS kept_at_gate,
                          MAX(CASE WHEN d.action = 'RESIDENT_APPROVED' THEN 1 ELSE 0 END) AS approved
                   FROM manacommunity.visitor_pass p
                   LEFT JOIN manacommunity.visitor_audit_log d ON d.visitor_pass_id = p.id
                        AND d.action IN ('REJECTED', 'DENIED', 'LEAVE_AT_GATE', 'RESIDENT_APPROVED')
                   WHERE p.community_id = :communityId AND p.created_at >= :from AND p.created_at < :to
                     AND EXISTS (SELECT 1 FROM manacommunity.visitor_audit_log c WHERE c.visitor_pass_id = p.id
                                 AND c.action = 'CREATED' AND c.performed_by LIKE 'Guard (%')
                   GROUP BY p.id, p.created_at, p.checked_in_at, p.status) r\s""";
    private static final String MINUTES_TO_ANSWER = "EXTRACT(EPOCH FROM (r.decided_at - r.created_at)) / 60.0";
    private static final String PARCELS = " FROM manacommunity.parcel_record r WHERE r.community_id = :communityId ";
    private static final String PARCELS_RECEIVED = PARCELS + "AND r.created_at >= :from AND r.created_at < :to ";
    private static final String PARCELS_COLLECTED = PARCELS + "AND r.collected_at >= :from AND r.collected_at < :to ";
    private static final String PARCELS_WAITING = PARCELS + "AND r.status = 'AWAITING_PICKUP' ";
    private static final String COURIER_ENTERED = ENTERED + "AND p.pass_type IN ('DELIVERY', 'COURIER') ";
    private static final String APP_ORDERS = " FROM manacommunity.express_delivery_passes e"
            + " WHERE e.community_id = :communityId AND e.checked_in_at >= :from AND e.checked_in_at < :to ";
    private static final String HELPERS = " FROM manacommunity.domestic_staff s WHERE s.community_id = :communityId ";
    private static final String MARKED = " FROM manacommunity.staff_attendance a"
            + " JOIN manacommunity.domestic_staff s ON s.id = a.staff_id"
            + " WHERE s.community_id = :communityId AND a.date >= :from AND a.date < :to ";
    /** Arriving and leaving are marked as separate records, so a person counts once a day. */
    private static final String DAYS_PRESENT = " FROM (SELECT DISTINCT a.staff_id, a.date, s.role" + MARKED
            + "AND a.status IN ('CHECKED_IN', 'CHECKED_OUT')) w ";
    private static final String UTILITY_VEHICLES = " FROM manacommunity.utility_vehicle_entry v"
            + " WHERE v.community_id = :communityId AND v.entered_at >= :from AND v.entered_at < :to ";
    private static final String ALERTS = " FROM manacommunity.security_alert x WHERE x.community_id = :communityId ";
    private static final String LINK = "/visitors";
    private static final String PARCELS_LINK = "/parcels";
    private static final String GATE_LINK = "/gate/operations";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "visitors" -> visitors(query, report);
            case "approvals" -> approvals(query, report);
            case "exits" -> exits(query, report);
            case "deliveries" -> deliveries(query, report);
            case "domestic-help" -> domesticHelp(query, report);
            case "gates" -> gates(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void visitors(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("entries", "Visitors who entered", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + ENTERED), Better.NEITHER, LINK)
                .kpi("exits", "Visitors who left", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + LEFT), Better.NEITHER, LINK)
                .kpi("refused", "Refused or cancelled", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT l.visitor_pass_id)" + REFUSED), Better.NEITHER, LINK)
                .kpi("inside", "Inside now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + INSIDE), LINK)
                .attention("waiting", "Visitors waiting for an answer",
                        sql.number(query, "SELECT COUNT(*)" + PASSES + "AND p.status = 'PENDING'"), Severity.WARNING, LINK)
                .attention("missing-exits", "Visitors inside for over 24 hours",
                        sql.number(query, "SELECT COUNT(*)" + INSIDE_TOO_LONG), Severity.WARNING, LINK)
                .chart("trend", "Entries and exits", ChartType.LINE, Unit.COUNT, List.of("Entered", "Left"),
                        sql.trend(query,
                                "SELECT CAST(p.checked_in_at AS DATE), COUNT(*)" + ENTERED + "GROUP BY CAST(p.checked_in_at AS DATE)",
                                "SELECT CAST(p.checked_out_at AS DATE), COUNT(*)" + LEFT + "GROUP BY CAST(p.checked_out_at AS DATE)"))
                .chart("types", "Who entered", ChartType.BAR, Unit.COUNT, "Visitors",
                        sql.points(query, "SELECT p.pass_type, COUNT(*)" + ENTERED + "GROUP BY p.pass_type ORDER BY 2 DESC"))
                .chart("passes", "Passes made, by where they stand now", ChartType.DONUT, Unit.COUNT, "Passes",
                        sql.points(query, "SELECT p.status, COUNT(*)" + PASSES
                                + "AND p.created_at >= :from AND p.created_at < :to GROUP BY p.status ORDER BY 2 DESC"));
    }

    private void approvals(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change requests = sql.change(query, "SELECT COUNT(*)" + REQUESTS);
        AnalyticsSql.Change answered = sql.change(query, "SELECT COUNT(*)" + REQUESTS + "WHERE r.decided_at IS NOT NULL");
        report.kpi("requests", "Approvals asked at the gate", Unit.COUNT, requests, Better.NEITHER, LINK)
                .kpi("answered", "Answered by a resident", Unit.PERCENT, AnalyticsSql.percent(answered, requests), Better.UP, null)
                .kpi("answer-time", "Average time to answer", Unit.MINUTES,
                        sql.change(query, "SELECT AVG(" + MINUTES_TO_ANSWER + ")" + REQUESTS), Better.DOWN, null)
                .kpi("refused", "Refused", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REQUESTS + "WHERE r.refused = 1"), Better.NEITHER, LINK)
                .chart("outcome", "What happened to requests", ChartType.DONUT, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT o.outcome, COUNT(*) FROM (SELECT CASE"
                                + " WHEN r.refused = 1 THEN 'Refused'"
                                + " WHEN r.kept_at_gate = 1 THEN 'Left at the gate'"
                                + " WHEN r.approved = 1 THEN 'Approved'"
                                + " WHEN r.checked_in_at IS NOT NULL THEN 'Entered with a code'"
                                + " WHEN r.status = 'PENDING' THEN 'Waiting'"
                                + " ELSE 'Not answered' END AS outcome" + REQUESTS + ") o GROUP BY o.outcome ORDER BY 2 DESC"))
                .chart("speed", "Time taken to answer", ChartType.BAR, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT b.band, COUNT(*) FROM (SELECT " + MINUTES_TO_ANSWER + " AS minutes, CASE"
                                + " WHEN " + MINUTES_TO_ANSWER + " < 1 THEN 'Under 1 minute'"
                                + " WHEN " + MINUTES_TO_ANSWER + " < 3 THEN '1–3 minutes'"
                                + " WHEN " + MINUTES_TO_ANSWER + " < 10 THEN '3–10 minutes'"
                                + " ELSE 'Over 10 minutes' END AS band" + REQUESTS
                                + "WHERE r.decided_at IS NOT NULL) b GROUP BY b.band ORDER BY MIN(b.minutes)"))
                .chart("hours", "When approval is asked", ChartType.BAR, Unit.COUNT, "Requests",
                        HourOfDay.points(sql, query, "SELECT EXTRACT(HOUR FROM r.created_at), COUNT(*)" + REQUESTS
                                + "GROUP BY EXTRACT(HOUR FROM r.created_at)"))
                .note("Only visitors added by a guard at the gate are counted here; visitors invited in advance need no answer.");
    }

    private void exits(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change entered = sql.change(query, "SELECT COUNT(*)" + ENTERED);
        AnalyticsSql.Change left = sql.change(query, "SELECT COUNT(*)" + ENTERED + "AND p.checked_out_at IS NOT NULL");
        String hoursInside = "EXTRACT(EPOCH FROM (LOCALTIMESTAMP - p.checked_in_at)) / 3600.0";
        report.kpi("recorded", "Entries with an exit recorded", Unit.PERCENT, AnalyticsSql.percent(left, entered), Better.UP, LINK)
                .kpi("stay", "Average visit", Unit.HOURS,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (p.checked_out_at - p.checked_in_at)) / 3600.0)" + LEFT),
                        Better.NEITHER, null)
                .kpi("inside", "Inside now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + INSIDE), LINK)
                .kpi("too-long", "Inside for over 24 hours", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + INSIDE_TOO_LONG), LINK)
                .chart("types", "Entries without an exit, by type", ChartType.BAR, Unit.COUNT, "Visitors",
                        sql.points(query, "SELECT p.pass_type, COUNT(*)" + ENTERED
                                + "AND p.checked_out_at IS NULL GROUP BY p.pass_type ORDER BY 2 DESC"))
                .chart("gates", "Entries without an exit, by entry gate", ChartType.BAR, Unit.COUNT, "Visitors",
                        sql.points(query, "SELECT p.gate_in, COUNT(*)" + ENTERED
                                + "AND p.checked_out_at IS NULL GROUP BY p.gate_in ORDER BY 2 DESC LIMIT 10"))
                .table("longest", "Longest without an exit",
                        List.of(Column.text("pass", "Pass number"), Column.text("type", "Type"), Column.text("gate", "Entry gate"),
                                Column.text("entered", "Entered on"), new Column("hours", "Inside for", Unit.HOURS)),
                        sql.rows(query, "SELECT CONCAT('#', p.id) AS pass, CAST(p.pass_type AS VARCHAR(20)) AS type, p.gate_in AS gate,"
                                + " CAST(p.checked_in_at AS DATE) AS entered, ROUND(" + hoursInside + ", 1) AS hours"
                                + INSIDE_TOO_LONG + "ORDER BY p.checked_in_at LIMIT 50"))
                .note("Overnight guests also appear here once they have been inside for 24 hours.");
    }

    private void deliveries(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("couriers", "Couriers who entered", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + COURIER_ENTERED), Better.NEITHER, LINK)
                .kpi("app-orders", "App orders let in", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + APP_ORDERS), Better.NEITHER, LINK)
                .kpi("received", "Parcels received", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + PARCELS_RECEIVED), Better.NEITHER, PARCELS_LINK)
                .kpi("collection-time", "Average time to collect a parcel", Unit.HOURS,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (r.collected_at - r.created_at)) / 3600.0)" + PARCELS_COLLECTED),
                        Better.DOWN, null)
                .kpi("waiting", "Parcels waiting now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + PARCELS_WAITING), PARCELS_LINK)
                .attention("old-parcels", "Parcels waiting for over 3 days",
                        sql.number(query, "SELECT COUNT(*)" + PARCELS_WAITING + "AND r.created_at < LOCALTIMESTAMP - INTERVAL '3' DAY"),
                        Severity.WARNING, PARCELS_LINK)
                .chart("parcels", "Parcels received and collected", ChartType.LINE, Unit.COUNT, List.of("Received", "Collected"),
                        sql.trend(query,
                                "SELECT CAST(r.created_at AS DATE), COUNT(*)" + PARCELS_RECEIVED + "GROUP BY CAST(r.created_at AS DATE)",
                                "SELECT CAST(r.collected_at AS DATE), COUNT(*)" + PARCELS_COLLECTED + "GROUP BY CAST(r.collected_at AS DATE)"))
                .chart("partners", "App orders by company", ChartType.BAR, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT e.partner, COUNT(*)" + APP_ORDERS + "GROUP BY e.partner ORDER BY 2 DESC"))
                .chart("outcomes", "App orders let in, by result", ChartType.DONUT, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT o.outcome, COUNT(*) FROM (SELECT CASE"
                                + " WHEN e.status = 'COMPLETED' THEN 'Left after delivery'"
                                + " WHEN e.status = 'RTO_CARRIED_OUT' THEN 'Taken back'"
                                + " WHEN e.status = 'CHECKED_IN' THEN 'No exit recorded'"
                                + " ELSE 'Other' END AS outcome" + APP_ORDERS + ") o GROUP BY o.outcome ORDER BY 2 DESC"))
                .chart("hours", "When deliveries arrive", ChartType.BAR, Unit.COUNT, List.of("Couriers", "App orders"),
                        HourOfDay.points(sql, query,
                                "SELECT EXTRACT(HOUR FROM p.checked_in_at), COUNT(*)" + COURIER_ENTERED
                                        + "GROUP BY EXTRACT(HOUR FROM p.checked_in_at)",
                                "SELECT EXTRACT(HOUR FROM e.checked_in_at), COUNT(*)" + APP_ORDERS
                                        + "GROUP BY EXTRACT(HOUR FROM e.checked_in_at)"));
    }

    private void domesticHelp(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("active", "Active domestic staff", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + HELPERS + "AND s.status = 'ACTIVE'"), null)
                .kpi("days", "Days worked", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + DAYS_PRESENT), Better.NEITHER, null)
                .kpi("people", "People who came", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT w.staff_id)" + DAYS_PRESENT), Better.NEITHER, null)
                .kpi("absences", "Absences marked", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + MARKED + "AND a.status = 'ABSENT'"), Better.DOWN, null)
                .attention("police", "Active staff without a police check",
                        sql.number(query, "SELECT COUNT(*)" + HELPERS + "AND s.status = 'ACTIVE' AND s.police_verified = FALSE"),
                        Severity.WARNING, null)
                .chart("trend", "Staff who came each day", ChartType.LINE, Unit.COUNT, "Staff",
                        sql.trend(query, "SELECT w.date, COUNT(*)" + DAYS_PRESENT + "GROUP BY w.date"))
                .chart("roles", "Days worked by role", ChartType.BAR, Unit.COUNT, "Days",
                        sql.points(query, "SELECT w.role, COUNT(*)" + DAYS_PRESENT + "GROUP BY w.role ORDER BY 2 DESC"))
                .chart("hours", "When staff arrive", ChartType.BAR, Unit.COUNT, "Arrivals",
                        HourOfDay.points(sql, query, "SELECT EXTRACT(HOUR FROM a.check_in_time), COUNT(*)" + MARKED
                                + "AND a.status = 'CHECKED_IN' AND a.check_in_time IS NOT NULL GROUP BY EXTRACT(HOUR FROM a.check_in_time)"))
                .chart("gates", "Arrivals by gate", ChartType.BAR, Unit.COUNT, "Arrivals",
                        sql.points(query, "SELECT a.check_in_gate, COUNT(*)" + MARKED
                                + "AND a.status = 'CHECKED_IN' GROUP BY a.check_in_gate ORDER BY 2 DESC LIMIT 10"))
                .note("Counted from attendance marked for domestic staff; a day nobody marked is not an absence.");
    }

    private void gates(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("entries", "Visitor entries", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + ENTERED), Better.NEITHER, LINK)
                .kpi("exits", "Visitor exits", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + LEFT), Better.NEITHER, LINK)
                .kpi("vehicles", "Utility vehicles", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + UTILITY_VEHICLES), Better.NEITHER, GATE_LINK)
                .kpi("alerts", "Barrier alerts", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ALERTS + "AND x.created_at >= :from AND x.created_at < :to"), Better.DOWN, null)
                .attention("open-alerts", "Barrier alerts nobody has looked at",
                        sql.number(query, "SELECT COUNT(*)" + ALERTS + "AND x.alert_status = 'OPEN'"), Severity.CRITICAL, null)
                .chart("hours", "Traffic by hour", ChartType.BAR, Unit.COUNT, List.of("Entered", "Left"),
                        HourOfDay.points(sql, query,
                                "SELECT EXTRACT(HOUR FROM p.checked_in_at), COUNT(*)" + ENTERED + "GROUP BY EXTRACT(HOUR FROM p.checked_in_at)",
                                "SELECT EXTRACT(HOUR FROM p.checked_out_at), COUNT(*)" + LEFT + "GROUP BY EXTRACT(HOUR FROM p.checked_out_at)"))
                .chart("utility", "Utility vehicles by type", ChartType.BAR, Unit.COUNT, "Vehicles",
                        sql.points(query, "SELECT v.vehicle_type, COUNT(*)" + UTILITY_VEHICLES + "GROUP BY v.vehicle_type ORDER BY 2 DESC"))
                .table("by-gate", "Traffic by gate",
                        List.of(Column.text("gate", "Gate"), new Column("entered", "Visitors in", Unit.COUNT),
                                new Column("departed", "Visitors out", Unit.COUNT), new Column("vehicles", "Utility vehicles", Unit.COUNT)),
                        sql.rows(query, "SELECT COALESCE(g.gate, 'Not recorded') AS gate, SUM(g.entered) AS entered,"
                                + " SUM(g.departed) AS departed, SUM(g.vehicles) AS vehicles FROM ("
                                + "SELECT p.gate_in AS gate, 1 AS entered, 0 AS departed, 0 AS vehicles" + ENTERED
                                + "UNION ALL SELECT p.gate_out, 0, 1, 0" + LEFT
                                + "UNION ALL SELECT v.gate, 0, 0, 1" + UTILITY_VEHICLES
                                + ") g GROUP BY COALESCE(g.gate, 'Not recorded') ORDER BY entered DESC, departed DESC LIMIT 50"))
                .note("Gates are listed under the name the guard entered.");
    }
}
