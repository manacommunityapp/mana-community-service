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
import com.manacommunity.api.constants.PermissionConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** The society's own projects and the defects the builder must fix before handover. */
@Component
@RequiredArgsConstructor
public class ProjectsAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "projects", "Projects and handover", "Community", "Society projects and builder handover",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(),
            List.of(PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("overview", "Overview", "Projects under way, finished and running late"),
                    new Page("milestones", "Milestones", "Steps due, finished and delayed"),
                    new Page("spending", "Spending", "Money spent against approved budgets"),
                    new Page("handover", "Builder handover", "Defects reported, fixed and holding up possession")));

    private static final String PROJECTS = " FROM manacommunity.cp_project p WHERE p.community_id = :communityId ";
    private static final String ACTIVE = PROJECTS + "AND p.status NOT IN ('PROPOSAL', 'VOTING', 'COMPLETED') ";
    private static final String LATE = ACTIVE + "AND p.target_date < CURRENT_DATE ";
    private static final String MILESTONES = " FROM manacommunity.cp_project_milestone m"
            + " JOIN manacommunity.cp_project p ON p.id = m.project_id WHERE p.community_id = :communityId ";
    private static final String DELAYED = MILESTONES + "AND m.progress_percent < 100 AND m.due_date < CURRENT_DATE ";
    private static final String EXPENSES = " FROM manacommunity.cp_project_expense e"
            + " JOIN manacommunity.cp_project p ON p.id = e.project_id WHERE p.community_id = :communityId"
            + " AND e.expense_date >= :from AND e.expense_date < :to ";
    private static final String SPENT =
            "(SELECT COALESCE(SUM(e.amount), 0) FROM manacommunity.cp_project_expense e WHERE e.project_id = p.id)";
    private static final String SNAGS = " FROM manacommunity.snag_items s WHERE s.community_id = :communityId ";
    private static final String SNAGS_LOGGED = SNAGS + "AND s.reported_at >= :from AND s.reported_at < :to ";
    private static final String SNAGS_OPEN = SNAGS + "AND s.status NOT IN ('RE_INSPECTION_PASSED', 'CLOSED') ";
    private static final String SNAGS_PASSED = SNAGS + "AND s.status IN ('RE_INSPECTION_PASSED', 'CLOSED')"
            + " AND s.re_inspection_date >= :from AND s.re_inspection_date < :to ";
    private static final String LINK = "/projects";
    private static final String HANDOVER_LINK = "/builder/handover";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "milestones" -> milestones(query, report);
            case "spending" -> spending(query, report);
            case "handover" -> handover(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("active", "Projects under way", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + ACTIVE), LINK)
                .kpi("late", "Past their target date", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + LATE), LINK)
                .kpi("completed", "Projects completed", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + PROJECTS
                        + "AND p.completed_date >= :from AND p.completed_date < :to"), Better.UP, LINK)
                .kpi("added", "Projects added", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + PROJECTS
                        + "AND p.created_at >= :from AND p.created_at < :to"), Better.NEITHER, LINK)
                .attention("late", "Projects past their target date",
                        sql.number(query, "SELECT COUNT(*)" + LATE), Severity.WARNING, LINK)
                .attention("over-budget", "Projects over their budget", overBudget(query), Severity.CRITICAL, LINK)
                .chart("stages", "Projects by stage", ChartType.BAR, Unit.COUNT, "Projects",
                        sql.points(query, "SELECT p.status, COUNT(*)" + PROJECTS + "GROUP BY p.status ORDER BY 2 DESC"))
                .chart("categories", "Projects by category", ChartType.DONUT, Unit.COUNT, "Projects",
                        sql.points(query, "SELECT p.category, COUNT(*)" + PROJECTS + "GROUP BY p.category ORDER BY 2 DESC"))
                .table("late-projects", "Projects past their target date",
                        List.of(Column.text("project", "Project"), Column.text("stage", "Stage"), Column.text("target", "Target date")),
                        sql.rows(query, "SELECT p.title AS project, p.status AS stage, p.target_date AS target"
                                + LATE + "ORDER BY p.target_date LIMIT 50"));
    }

    private void milestones(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("due", "Milestones due", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + MILESTONES
                        + "AND m.due_date >= :from AND m.due_date < :to"), Better.NEITHER, LINK)
                .kpi("completed", "Milestones completed", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + MILESTONES
                        + "AND m.completed_date >= :from AND m.completed_date < :to"), Better.UP, LINK)
                .kpi("delayed", "Delayed now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + DELAYED), LINK)
                .attention("delayed", "Milestones past their due date",
                        sql.number(query, "SELECT COUNT(*)" + DELAYED), Severity.WARNING, LINK)
                .chart("trend", "Milestones completed", ChartType.LINE, Unit.COUNT, "Milestones",
                        sql.trend(query, "SELECT m.completed_date, COUNT(*)" + MILESTONES
                                + "AND m.completed_date >= :from AND m.completed_date < :to GROUP BY m.completed_date"))
                .table("delayed-milestones", "Delayed milestones",
                        List.of(Column.text("milestone", "Milestone"), Column.text("project", "Project"),
                                Column.text("due", "Due"), new Column("progress", "Progress", Unit.PERCENT)),
                        sql.rows(query, "SELECT m.title AS milestone, p.title AS project, m.due_date AS due,"
                                + " m.progress_percent AS progress" + DELAYED + "ORDER BY m.due_date LIMIT 100"));
    }

    private void spending(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("spent", "Spent", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(e.amount), 0)" + EXPENSES), Better.NEITHER, LINK)
                .kpi("budget", "Budget of projects under way", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(p.approved_budget), 0)" + ACTIVE), LINK)
                .kpi("over", "Projects over budget", Unit.COUNT, overBudget(query), LINK)
                .chart("trend", "Spending", ChartType.LINE, Unit.CURRENCY, "Spent",
                        sql.trend(query, "SELECT e.expense_date, SUM(e.amount)" + EXPENSES + "GROUP BY e.expense_date"))
                .chart("kinds", "Spending by kind", ChartType.BAR, Unit.CURRENCY, "Spent",
                        sql.points(query, "SELECT e.category, SUM(e.amount)" + EXPENSES + "GROUP BY e.category ORDER BY 2 DESC"))
                .table("budgets", "Budget and spending to date",
                        List.of(Column.text("project", "Project"), new Column("budget", "Budget", Unit.CURRENCY),
                                new Column("spent", "Spent", Unit.CURRENCY), new Column("used", "Used", Unit.PERCENT)),
                        sql.rows(query, "SELECT p.title AS project, p.approved_budget AS budget, " + SPENT + " AS spent, ROUND("
                                + SPENT + " * 100.0 / NULLIF(p.approved_budget, 0), 1) AS used"
                                + PROJECTS + "AND p.status NOT IN ('PROPOSAL', 'VOTING') ORDER BY spent DESC LIMIT 100"));
    }

    private void handover(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("logged", "Defects reported", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + SNAGS_LOGGED), Better.DOWN, HANDOVER_LINK)
                .kpi("passed", "Passed re-inspection", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + SNAGS_PASSED), Better.UP, HANDOVER_LINK)
                .kpi("open", "Open now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + SNAGS_OPEN), HANDOVER_LINK)
                .kpi("time", "Average time from report to pass", Unit.HOURS, sql.change(query,
                        "SELECT AVG(EXTRACT(EPOCH FROM (s.re_inspection_date - s.reported_at)) / 3600.0)" + SNAGS_PASSED),
                        Better.DOWN, null)
                .attention("blocking", "Open defects that hold up possession",
                        sql.number(query, "SELECT COUNT(*)" + SNAGS_OPEN + "AND s.possession_blocker = TRUE"),
                        Severity.CRITICAL, HANDOVER_LINK)
                .attention("late", "Open defects past their target date",
                        sql.number(query, "SELECT COUNT(*)" + SNAGS_OPEN + "AND s.target_resolution_date < CURRENT_DATE"),
                        Severity.WARNING, HANDOVER_LINK)
                .chart("severity", "Open defects by severity", ChartType.DONUT, Unit.COUNT, "Defects",
                        sql.points(query, "SELECT s.severity, COUNT(*)" + SNAGS_OPEN + "GROUP BY s.severity ORDER BY 2 DESC"))
                .chart("categories", "Defects reported by category", ChartType.BAR, Unit.COUNT, "Defects",
                        sql.points(query, "SELECT s.category, COUNT(*)" + SNAGS_LOGGED + "GROUP BY s.category ORDER BY 2 DESC"))
                .table("towers", "Defects by tower",
                        List.of(Column.text("tower", "Tower"), new Column("total", "All defects", Unit.COUNT),
                                new Column("unresolved", "Open", Unit.COUNT),
                                new Column("rework", "Sent back for rework", Unit.COUNT)),
                        sql.rows(query, "SELECT s.tower_name AS tower, COUNT(*) AS total,"
                                + " SUM(CASE WHEN s.status NOT IN ('RE_INSPECTION_PASSED', 'CLOSED') THEN 1 ELSE 0 END) AS unresolved,"
                                + " SUM(s.rework_count) AS rework"
                                + SNAGS + "GROUP BY s.tower_name ORDER BY unresolved DESC, tower LIMIT 100"));
    }

    private java.math.BigDecimal overBudget(AnalyticsQuery query) {
        return sql.number(query, "SELECT COUNT(*)" + PROJECTS + "AND " + SPENT + " > p.approved_budget");
    }
}
