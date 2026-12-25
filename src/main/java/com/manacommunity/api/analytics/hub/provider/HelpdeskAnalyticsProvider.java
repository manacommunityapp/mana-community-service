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

/** Complaints: volume, deadlines, where they come from, who resolves them and how residents rate it. */
@Component
@RequiredArgsConstructor
public class HelpdeskAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "helpdesk", "Helpdesk", "Operations", "Complaints, deadlines, staff workload and resident ratings",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_HELPDESK),
            List.of(PermissionConstants.MANAGE_TICKETS),
            List.of(
                    new Page("overview", "Overview", "Tickets raised, resolved and still open"),
                    new Page("deadlines", "Deadlines", "Tickets past or close to their promised time"),
                    new Page("categories", "Categories", "What residents complain about and where"),
                    new Page("staff", "Staff", "Workload and resolution time for each person"),
                    new Page("satisfaction", "Satisfaction", "Ratings residents gave after resolution")));

    private static final String TICKETS = " FROM manacommunity.helpdesk_ticket t WHERE t.community_id = :communityId ";
    private static final String RAISED = TICKETS + "AND t.created_at >= :from AND t.created_at < :to ";
    private static final String RESOLVED = TICKETS + "AND t.resolved_at >= :from AND t.resolved_at < :to ";
    private static final String UNRESOLVED = TICKETS + "AND t.status IN ('OPEN', 'IN_PROGRESS', 'ON_HOLD') ";
    private static final String HOURS_TO_RESOLVE = "EXTRACT(EPOCH FROM (t.resolved_at - t.created_at)) / 3600.0";
    private static final String HOURS_OPEN = "EXTRACT(EPOCH FROM (LOCALTIMESTAMP - t.created_at)) / 3600.0";
    private static final String LINK = "/helpdesk";
    private static final String DEADLINES_LINK = "/helpdesk/sla";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "deadlines" -> deadlines(query, report);
            case "categories" -> categories(query, report);
            case "staff" -> staff(query, report);
            case "satisfaction" -> satisfaction(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("raised", "Tickets raised", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + RAISED), Better.DOWN, LINK)
                .kpi("resolved", "Tickets resolved", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + RESOLVED), Better.UP, LINK)
                .kpi("unresolved", "Unresolved now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + UNRESOLVED), LINK)
                .kpi("resolution-time", "Average time to resolve", Unit.HOURS,
                        sql.change(query, "SELECT AVG(" + HOURS_TO_RESOLVE + ")" + RESOLVED), Better.DOWN, null)
                .attention("overdue", "Unresolved tickets past their deadline", overdue(query), Severity.CRITICAL, DEADLINES_LINK)
                .attention("unassigned", "Unresolved tickets with nobody assigned",
                        sql.number(query, "SELECT COUNT(*)" + UNRESOLVED + "AND t.assigned_to IS NULL"), Severity.WARNING, LINK)
                .attention("reopened", "Unresolved tickets that were reopened",
                        sql.number(query, "SELECT COUNT(*)" + UNRESOLVED + "AND t.reopen_count > 0"), Severity.WARNING, LINK)
                .chart("trend", "Raised and resolved", ChartType.LINE, Unit.COUNT, List.of("Raised", "Resolved"),
                        sql.trend(query,
                                "SELECT CAST(t.created_at AS DATE), COUNT(*)" + RAISED + "GROUP BY CAST(t.created_at AS DATE)",
                                "SELECT CAST(t.resolved_at AS DATE), COUNT(*)" + RESOLVED + "GROUP BY CAST(t.resolved_at AS DATE)"))
                .chart("status", "Status of tickets raised", ChartType.DONUT, Unit.COUNT, "Tickets",
                        sql.points(query, "SELECT t.status, COUNT(*)" + RAISED + "GROUP BY t.status ORDER BY 2 DESC"))
                .chart("priority", "Priority of tickets raised", ChartType.BAR, Unit.COUNT, "Tickets",
                        sql.points(query, "SELECT t.priority, COUNT(*)" + RAISED + "GROUP BY t.priority ORDER BY 2 DESC"))
                .chart("age", "Age of unresolved tickets", ChartType.BAR, Unit.COUNT, "Tickets",
                        sql.points(query, "SELECT a.age, COUNT(*) FROM (SELECT CASE"
                                + " WHEN " + HOURS_OPEN + " < 48 THEN '0–1 days'"
                                + " WHEN " + HOURS_OPEN + " < 96 THEN '2–3 days'"
                                + " WHEN " + HOURS_OPEN + " < 192 THEN '4–7 days'"
                                + " WHEN " + HOURS_OPEN + " < 384 THEN '8–15 days'"
                                + " ELSE 'Over 15 days' END AS age, t.created_at" + UNRESOLVED
                                + ") a GROUP BY a.age ORDER BY MAX(a.created_at) DESC"));
    }

    private void deadlines(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String withDeadline = RESOLVED + "AND t.sla_due_at IS NOT NULL ";
        AnalyticsSql.Change measured = sql.change(query, "SELECT COUNT(*)" + withDeadline);
        AnalyticsSql.Change onTime = sql.change(query, "SELECT COUNT(*)" + withDeadline + "AND t.resolved_at <= t.sla_due_at");
        String dueSoon = UNRESOLVED + "AND t.sla_due_at >= LOCALTIMESTAMP AND t.sla_due_at < LOCALTIMESTAMP + INTERVAL '1' DAY ";
        report.kpi("on-time", "Resolved on time", Unit.PERCENT, AnalyticsSql.percent(onTime, measured), Better.UP, DEADLINES_LINK)
                .kpi("overdue", "Overdue now", Unit.COUNT, overdue(query), DEADLINES_LINK)
                .kpi("due-soon", "Due in the next 24 hours", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + dueSoon), DEADLINES_LINK)
                .kpi("escalated", "Escalated tickets raised", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + RAISED + "AND t.is_escalated = TRUE"), Better.DOWN, DEADLINES_LINK)
                .chart("outcome", "Resolved on time and late", ChartType.LINE, Unit.COUNT, List.of("On time", "Late"),
                        sql.trend(query,
                                "SELECT CAST(t.resolved_at AS DATE), COUNT(*)" + withDeadline
                                        + "AND t.resolved_at <= t.sla_due_at GROUP BY CAST(t.resolved_at AS DATE)",
                                "SELECT CAST(t.resolved_at AS DATE), COUNT(*)" + withDeadline
                                        + "AND t.resolved_at > t.sla_due_at GROUP BY CAST(t.resolved_at AS DATE)"))
                .chart("escalation", "Escalation level of unresolved tickets", ChartType.BAR, Unit.COUNT, "Tickets",
                        sql.points(query, "SELECT CONCAT('Level ', t.escalation_level), COUNT(*)" + UNRESOLVED
                                + "GROUP BY t.escalation_level ORDER BY t.escalation_level"))
                .table("overdue-tickets", "Longest overdue",
                        List.of(Column.text("ticket", "Ticket"), Column.text("subject", "Subject"),
                                Column.text("priority", "Priority"), new Column("hours", "Overdue by", Unit.HOURS)),
                        sql.rows(query, "SELECT t.ticket_number AS ticket, t.subject AS subject, t.priority AS priority,"
                                + " ROUND(EXTRACT(EPOCH FROM (LOCALTIMESTAMP - t.sla_due_at)) / 3600.0, 1) AS hours"
                                + UNRESOLVED + "AND t.sla_due_at < LOCALTIMESTAMP ORDER BY t.sla_due_at LIMIT 50"))
                .note("Time on hold is not subtracted from the deadline here.");
    }

    private void categories(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.chart("categories", "Tickets raised by category", ChartType.BAR, Unit.COUNT, "Tickets",
                        sql.points(query, "SELECT t.category, COUNT(*)" + RAISED + "GROUP BY t.category ORDER BY 2 DESC"))
                .chart("areas", "Tickets raised by location", ChartType.BAR, Unit.COUNT, "Tickets",
                        sql.points(query, "SELECT t.location_area, COUNT(*)" + RAISED
                                + "AND t.location_area IS NOT NULL GROUP BY t.location_area ORDER BY 2 DESC LIMIT 10"))
                .table("category-detail", "Category detail",
                        List.of(Column.text("category", "Category"), new Column("raised", "Raised", Unit.COUNT),
                                new Column("unresolved", "Unresolved", Unit.COUNT),
                                new Column("overdue", "Past deadline", Unit.COUNT),
                                new Column("reopened", "Reopened", Unit.COUNT),
                                new Column("hours", "Average time to resolve", Unit.HOURS)),
                        sql.rows(query, "SELECT t.category AS category, COUNT(*) AS raised,"
                                + " SUM(CASE WHEN t.status IN ('OPEN', 'IN_PROGRESS', 'ON_HOLD') THEN 1 ELSE 0 END) AS unresolved,"
                                + " SUM(CASE WHEN t.sla_due_at < COALESCE(t.resolved_at, LOCALTIMESTAMP) THEN 1 ELSE 0 END) AS overdue,"
                                + " SUM(CASE WHEN t.reopen_count > 0 THEN 1 ELSE 0 END) AS reopened,"
                                + " ROUND(AVG(" + HOURS_TO_RESOLVE + "), 1) AS hours"
                                + RAISED + "GROUP BY t.category ORDER BY raised DESC"));
    }

    private void staff(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.table("staff-detail", "Tickets by person assigned",
                List.of(Column.text("person", "Person"), new Column("resolved", "Resolved in period", Unit.COUNT),
                        new Column("unresolved", "Unresolved now", Unit.COUNT),
                        new Column("hours", "Average time to resolve", Unit.HOURS),
                        new Column("rating", "Average rating", Unit.RATING)),
                sql.rows(query, "SELECT u.full_name AS person,"
                        + " SUM(CASE WHEN t.resolved_at >= :from AND t.resolved_at < :to THEN 1 ELSE 0 END) AS resolved,"
                        + " SUM(CASE WHEN t.status IN ('OPEN', 'IN_PROGRESS', 'ON_HOLD') THEN 1 ELSE 0 END) AS unresolved,"
                        + " ROUND(AVG(CASE WHEN t.resolved_at >= :from AND t.resolved_at < :to THEN " + HOURS_TO_RESOLVE
                        + " END), 1) AS hours,"
                        + " ROUND(AVG(CASE WHEN t.resolved_at >= :from AND t.resolved_at < :to"
                        + " THEN CAST(t.satisfaction_rating AS NUMERIC(10, 2)) END), 1) AS rating"
                        + " FROM manacommunity.helpdesk_ticket t JOIN manacommunity.app_user u ON u.id = t.assigned_to"
                        + " WHERE t.community_id = :communityId AND (t.status IN ('OPEN', 'IN_PROGRESS', 'ON_HOLD')"
                        + " OR (t.resolved_at >= :from AND t.resolved_at < :to))"
                        + " GROUP BY u.id, u.full_name ORDER BY resolved DESC, unresolved DESC LIMIT 100"));
    }

    private void satisfaction(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String rated = RESOLVED + "AND t.satisfaction_rating IS NOT NULL ";
        AnalyticsSql.Change ratings = sql.change(query, "SELECT COUNT(*)" + rated);
        report.kpi("rating", "Average rating", Unit.RATING,
                        sql.change(query, "SELECT AVG(CAST(t.satisfaction_rating AS NUMERIC(10, 2)))" + rated), Better.UP, LINK)
                .kpi("ratings", "Ratings given", Unit.COUNT, ratings, Better.UP, LINK)
                .kpi("response", "Resolved tickets rated", Unit.PERCENT,
                        AnalyticsSql.percent(ratings, sql.change(query, "SELECT COUNT(*)" + RESOLVED)), Better.UP, null)
                .chart("spread", "Ratings given", ChartType.BAR, Unit.COUNT, "Tickets",
                        sql.points(query, "SELECT CONCAT(t.satisfaction_rating, ' of 5'), COUNT(*)" + rated
                                + "GROUP BY t.satisfaction_rating ORDER BY t.satisfaction_rating"))
                .table("by-category", "Rating by category",
                        List.of(Column.text("category", "Category"), new Column("ratings", "Ratings", Unit.COUNT),
                                new Column("rating", "Average rating", Unit.RATING)),
                        sql.rows(query, "SELECT t.category AS category, COUNT(*) AS ratings,"
                                + " ROUND(AVG(CAST(t.satisfaction_rating AS NUMERIC(10, 2))), 1) AS rating"
                                + rated + "GROUP BY t.category ORDER BY rating"));
    }

    private java.math.BigDecimal overdue(AnalyticsQuery query) {
        return sql.number(query, "SELECT COUNT(*)" + UNRESOLVED + "AND t.sla_due_at < LOCALTIMESTAMP");
    }
}
