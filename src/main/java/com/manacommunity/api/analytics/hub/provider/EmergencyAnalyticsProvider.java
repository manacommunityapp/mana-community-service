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

/** Emergencies: SOS alerts and how quickly they are answered, evacuations, and alerts raised by guards. */
@Component
@RequiredArgsConstructor
public class EmergencyAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "emergency", "Emergency", "Security", "SOS alerts, response times and evacuations",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_EMERGENCY),
            List.of(PermissionConstants.MANAGE_GUARDS),
            List.of(
                    new Page("alerts", "SOS alerts", "Alerts raised, closed and still open"),
                    new Page("response", "Response times", "Time to acknowledge, arrive and close"),
                    new Page("evacuations", "Evacuations", "People alerted and accounted for, and gate orders"),
                    new Page("guard-alerts", "Guard alerts", "Calls for help from guards on duty")));

    private static final String ALERTS = " FROM manacommunity.sos_incident i WHERE i.community_id = :communityId ";
    private static final String RAISED = ALERTS + "AND i.triggered_at >= :from AND i.triggered_at < :to ";
    private static final String CLOSED = ALERTS + "AND i.resolved_at >= :from AND i.resolved_at < :to ";
    private static final String OPEN = ALERTS + "AND i.status NOT IN ('RESOLVED', 'FALSE_ALARM') ";
    private static final String TO_ACKNOWLEDGE = "EXTRACT(EPOCH FROM (i.acknowledged_at - i.triggered_at)) / 60.0";
    private static final String TO_ARRIVE = "EXTRACT(EPOCH FROM (i.arrived_at - i.triggered_at)) / 60.0";
    private static final String TO_CLOSE = "EXTRACT(EPOCH FROM (i.resolved_at - i.triggered_at)) / 60.0";
    private static final String EVACUATIONS = " FROM manacommunity.evacuation_broadcasts b WHERE b.community_id = :communityId"
            + " AND b.created_at >= :from AND b.created_at < :to ";
    private static final String PEOPLE = " FROM manacommunity.evacuation_muster_roster m"
            + " JOIN manacommunity.evacuation_broadcasts b ON b.id = m.broadcast_id WHERE b.community_id = :communityId"
            + " AND b.created_at >= :from AND b.created_at < :to ";
    private static final String GATE_ORDERS = " FROM manacommunity.gate_lockdown_log l WHERE l.community_id = :communityId"
            + " AND l.created_at >= :from AND l.created_at < :to ";
    private static final String ALL_GUARD_ALERTS = " FROM manacommunity.guard_sos g WHERE g.community_id = :communityId ";
    private static final String GUARD_ALERTS = ALL_GUARD_ALERTS + "AND g.created_at >= :from AND g.created_at < :to ";
    private static final String LINK = "/emergency";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "alerts" -> alerts(query, report);
            case "response" -> response(query, report);
            case "evacuations" -> evacuations(query, report);
            case "guard-alerts" -> guardAlerts(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void alerts(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change closed = sql.change(query, "SELECT COUNT(*)" + CLOSED);
        AnalyticsSql.Change falseAlarms = sql.change(query, "SELECT COUNT(*)" + CLOSED + "AND i.status = 'FALSE_ALARM'");
        report.kpi("raised", "Alerts raised", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + RAISED), Better.DOWN, LINK)
                .kpi("closed", "Alerts closed", Unit.COUNT, closed, Better.NEITHER, LINK)
                .kpi("false-alarms", "Closed as a false alarm", Unit.PERCENT, AnalyticsSql.percent(falseAlarms, closed), Better.DOWN, LINK)
                .kpi("open", "Open now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + OPEN), LINK)
                .attention("unanswered", "Open alerts nobody has acknowledged",
                        sql.number(query, "SELECT COUNT(*)" + OPEN + "AND i.acknowledged_at IS NULL"), Severity.CRITICAL, LINK)
                .chart("trend", "Alerts raised", ChartType.LINE, Unit.COUNT, "Alerts",
                        sql.trend(query, "SELECT CAST(i.triggered_at AS DATE), COUNT(*)" + RAISED + "GROUP BY CAST(i.triggered_at AS DATE)"))
                .chart("types", "Alerts by type", ChartType.BAR, Unit.COUNT, "Alerts",
                        sql.points(query, "SELECT i.emergency_type, COUNT(*)" + RAISED + "GROUP BY i.emergency_type ORDER BY 2 DESC"))
                .chart("severity", "Alerts by severity", ChartType.DONUT, Unit.COUNT, "Alerts",
                        sql.points(query, "SELECT i.severity, COUNT(*)" + RAISED + "GROUP BY i.severity ORDER BY 2 DESC"))
                .chart("hours", "When alerts are raised", ChartType.BAR, Unit.COUNT, "Alerts",
                        HourOfDay.points(sql, query, "SELECT EXTRACT(HOUR FROM i.triggered_at), COUNT(*)" + RAISED
                                + "GROUP BY EXTRACT(HOUR FROM i.triggered_at)"));
    }

    private void response(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String arrived = RAISED + "AND i.arrived_at IS NOT NULL ";
        AnalyticsSql.Change arrivals = sql.change(query, "SELECT COUNT(*)" + arrived);
        AnalyticsSql.Change inTime = sql.change(query, "SELECT COUNT(*)" + arrived
                + "AND EXTRACT(EPOCH FROM (i.arrived_at - i.triggered_at)) <= i.sla_target_seconds");
        report.kpi("acknowledge", "Average time to acknowledge", Unit.MINUTES,
                        sql.change(query, "SELECT AVG(" + TO_ACKNOWLEDGE + ")" + RAISED), Better.DOWN, LINK)
                .kpi("arrive", "Average time to arrive", Unit.MINUTES,
                        sql.change(query, "SELECT AVG(" + TO_ARRIVE + ")" + RAISED), Better.DOWN, LINK)
                .kpi("close", "Average time to close", Unit.MINUTES,
                        sql.change(query, "SELECT AVG(" + TO_CLOSE + ")" + RAISED), Better.DOWN, LINK)
                .kpi("in-time", "Arrivals within the target time", Unit.PERCENT, AnalyticsSql.percent(inTime, arrivals), Better.UP, LINK)
                .chart("speed", "Time to acknowledge", ChartType.BAR, Unit.COUNT, "Alerts",
                        sql.points(query, "SELECT b.band, COUNT(*) FROM (SELECT COALESCE(" + TO_ACKNOWLEDGE + ", 1000000) AS minutes, CASE"
                                + " WHEN i.acknowledged_at IS NULL THEN 'Not acknowledged'"
                                + " WHEN " + TO_ACKNOWLEDGE + " < 1 THEN 'Under 1 minute'"
                                + " WHEN " + TO_ACKNOWLEDGE + " < 3 THEN '1–3 minutes'"
                                + " WHEN " + TO_ACKNOWLEDGE + " < 10 THEN '3–10 minutes'"
                                + " ELSE 'Over 10 minutes' END AS band" + RAISED + ") b GROUP BY b.band ORDER BY MIN(b.minutes)"))
                .table("types", "Response by type of alert",
                        List.of(Column.text("type", "Type"), new Column("raised", "Raised", Unit.COUNT),
                                new Column("acknowledge", "Time to acknowledge", Unit.MINUTES),
                                new Column("arrive", "Time to arrive", Unit.MINUTES), new Column("close_time", "Time to close", Unit.MINUTES)),
                        sql.rows(query, "SELECT CAST(i.emergency_type AS VARCHAR(40)) AS type, COUNT(*) AS raised,"
                                + " ROUND(AVG(" + TO_ACKNOWLEDGE + "), 1) AS acknowledge, ROUND(AVG(" + TO_ARRIVE + "), 1) AS arrive,"
                                + " ROUND(AVG(" + TO_CLOSE + "), 1) AS close_time" + RAISED
                                + "GROUP BY i.emergency_type ORDER BY raised DESC"))
                .note("Averages leave out alerts for which the step was not recorded, such as an alert closed before anyone arrived.");
    }

    private void evacuations(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change people = sql.change(query, "SELECT COUNT(*)" + PEOPLE);
        AnalyticsSql.Change safe = sql.change(query, "SELECT COUNT(*)" + PEOPLE + "AND m.marked_safe_at IS NOT NULL");
        report.kpi("evacuations", "Evacuations called", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + EVACUATIONS), Better.DOWN, LINK)
                .kpi("people", "People alerted", Unit.COUNT, people, Better.NEITHER, LINK)
                .kpi("safe", "Marked safe", Unit.PERCENT, AnalyticsSql.percent(safe, people), Better.UP, LINK)
                .kpi("safe-time", "Average time to be marked safe", Unit.MINUTES,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (m.marked_safe_at - b.created_at)) / 60.0)" + PEOPLE), Better.DOWN, null)
                .chart("groups", "People alerted by group", ChartType.BAR, Unit.COUNT, List.of("Alerted", "Marked safe"),
                        sql.points(query, "SELECT m.person_category, COUNT(*), SUM(CASE WHEN m.marked_safe_at IS NOT NULL THEN 1 ELSE 0 END)"
                                + PEOPLE + "GROUP BY m.person_category ORDER BY 2 DESC"))
                .chart("gate-orders", "Orders given to the gates", ChartType.BAR, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT l.lockdown_directive, COUNT(*)" + GATE_ORDERS + "GROUP BY l.lockdown_directive ORDER BY 2 DESC"))
                .table("broadcasts", "Evacuations",
                        List.of(Column.text("called", "Date"), Column.text("tower", "Tower"), Column.text("reason", "Reason"),
                                new Column("people", "People alerted", Unit.COUNT), new Column("safe", "Marked safe", Unit.COUNT)),
                        sql.rows(query, "SELECT CAST(b.created_at AS DATE) AS called, b.tower_block AS tower, b.emergency_type AS reason,"
                                + " (SELECT COUNT(*) FROM manacommunity.evacuation_muster_roster m WHERE m.broadcast_id = b.id) AS people,"
                                + " (SELECT COUNT(*) FROM manacommunity.evacuation_muster_roster m WHERE m.broadcast_id = b.id"
                                + " AND m.marked_safe_at IS NOT NULL) AS safe"
                                + EVACUATIONS + "ORDER BY b.created_at DESC LIMIT 50"))
                .note("Practice evacuations are not marked separately, so they are included.");
    }

    private void guardAlerts(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String toAnswer = "EXTRACT(EPOCH FROM (g.acknowledged_at - g.created_at)) / 60.0";
        AnalyticsSql.Change raised = sql.change(query, "SELECT COUNT(*)" + GUARD_ALERTS);
        AnalyticsSql.Change answered = sql.change(query, "SELECT COUNT(*)" + GUARD_ALERTS + "AND g.acknowledged_at IS NOT NULL");
        report.kpi("raised", "Alerts from guards", Unit.COUNT, raised, Better.DOWN, LINK)
                .kpi("answered", "Acknowledged", Unit.PERCENT, AnalyticsSql.percent(answered, raised), Better.UP, LINK)
                .kpi("answer-time", "Average time to acknowledge", Unit.MINUTES,
                        sql.change(query, "SELECT AVG(" + toAnswer + ")" + GUARD_ALERTS), Better.DOWN, null)
                .attention("waiting", "Guard alerts nobody has acknowledged",
                        sql.number(query, "SELECT COUNT(*)" + ALL_GUARD_ALERTS + "AND g.status = 'ACTIVE'"), Severity.CRITICAL, LINK)
                .chart("trend", "Alerts from guards", ChartType.LINE, Unit.COUNT, List.of("Raised", "Acknowledged"),
                        sql.trend(query,
                                "SELECT CAST(g.created_at AS DATE), COUNT(*)" + GUARD_ALERTS + "GROUP BY CAST(g.created_at AS DATE)",
                                "SELECT CAST(g.created_at AS DATE), COUNT(*)" + GUARD_ALERTS
                                        + "AND g.acknowledged_at IS NOT NULL GROUP BY CAST(g.created_at AS DATE)"))
                .chart("hours", "When guards call for help", ChartType.BAR, Unit.COUNT, "Alerts",
                        HourOfDay.points(sql, query, "SELECT EXTRACT(HOUR FROM g.created_at), COUNT(*)" + GUARD_ALERTS
                                + "GROUP BY EXTRACT(HOUR FROM g.created_at)"));
    }
}
