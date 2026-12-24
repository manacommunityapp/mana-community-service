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

/**
 * Society staff HR, attendance, leave approvals, contractor workforce and payroll run totals.
 * All HR tables join through {@code hr_organizations.community_id = :communityId}. Only society-level
 * payroll run aggregates are shown; named employee salaries, bank details and individual payslips are omitted.
 */
@Component
@RequiredArgsConstructor
public class HrAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "hr", "HR and payroll", "Business",
            "Staff headcount, daily attendance, leave approvals, contractors and payroll runs",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_HRM),
            List.of(PermissionConstants.VIEW_ADMIN, PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("overview", "Overview", "Workforce size, attendance, pending leaves and contractors"),
                    new Page("attendance", "Attendance", "Daily check-ins, late arrivals, work hours and overtime"),
                    new Page("leaves", "Leaves", "Leave requests, approvals and days taken"),
                    new Page("payroll", "Payroll and contractors", "Aggregate payroll runs and contractor compliance")));

    private static final String EMP = " FROM manacommunity.hr_employees e"
            + " JOIN manacommunity.hr_organizations o ON o.id = e.organization_id WHERE o.community_id = :communityId ";
    private static final String ATT = " FROM manacommunity.hr_attendance a"
            + " JOIN manacommunity.hr_organizations o ON o.id = a.organization_id WHERE o.community_id = :communityId ";
    private static final String ATT_PERIOD = ATT + "AND a.attendance_date >= :from AND a.attendance_date < :to ";
    private static final String LEAVES = " FROM manacommunity.hr_leave_requests l"
            + " JOIN manacommunity.hr_organizations o ON o.id = l.organization_id WHERE o.community_id = :communityId ";
    private static final String LEAVES_PERIOD = LEAVES + "AND l.created_at >= :from AND l.created_at < :to ";
    private static final String RUNS = " FROM manacommunity.hr_payroll_runs r"
            + " JOIN manacommunity.hr_organizations o ON o.id = r.organization_id WHERE o.community_id = :communityId ";
    private static final String CONTRACTORS = " FROM manacommunity.hr_contractor_worker w"
            + " JOIN manacommunity.hr_organizations o ON o.id = w.organization_id WHERE o.community_id = :communityId ";

    private static final String LINK = "/hrm";
    private static final String STAFF_LINK = "/staff";
    private static final String PAYROLL_LINK = "/staff/payroll";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "attendance" -> attendance(query, report);
            case "leaves" -> leaves(query, report);
            case "payroll" -> payroll(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change totalAtt = sql.change(query, "SELECT COUNT(*)" + ATT_PERIOD);
        AnalyticsSql.Change presentAtt = sql.change(query,
                "SELECT COUNT(*)" + ATT_PERIOD + "AND a.attendance_status IN ('PRESENT', 'LATE', 'HALF_DAY')");
        report.kpi("employees", "Active employees", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + EMP + "AND e.employment_status = 'ACTIVE'"), LINK)
                .kpi("attendance-rate", "Attendance rate", Unit.PERCENT,
                        AnalyticsSql.percent(presentAtt, totalAtt), Better.UP, STAFF_LINK)
                .kpi("pending-leaves", "Pending leave requests", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + LEAVES
                                + "AND l.approval_status IN ('PENDING', 'L1_APPROVED')"), STAFF_LINK)
                .kpi("contractors", "Active contractor workers", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + CONTRACTORS + "AND w.status = 'ACTIVE'"), STAFF_LINK)
                .attention("leave-queue", "Leave requests waiting for approval",
                        sql.number(query, "SELECT COUNT(*)" + LEAVES
                                + "AND l.approval_status IN ('PENDING', 'L1_APPROVED')"), Severity.WARNING, LINK)
                .chart("employment-type", "Active staff by employment type", ChartType.DONUT, Unit.COUNT, "Staff",
                        sql.points(query, "SELECT e.employment_type, COUNT(*)" + EMP
                                + "AND e.employment_status = 'ACTIVE' GROUP BY e.employment_type ORDER BY 2 DESC"))
                .chart("employment-status", "Workforce by status", ChartType.BAR, Unit.COUNT, "Staff",
                        sql.points(query, "SELECT e.employment_status, COUNT(*)" + EMP
                                + "GROUP BY e.employment_status ORDER BY 2 DESC"))
                .note("Only organizations linked to this society are counted. Unused onboarding templates and named employee salary records are omitted.");
    }

    private void attendance(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("present", "Present / worked days", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ATT_PERIOD
                                + "AND a.attendance_status IN ('PRESENT', 'LATE', 'HALF_DAY')"), Better.UP, STAFF_LINK)
                .kpi("late", "Late check-ins", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ATT_PERIOD + "AND a.attendance_status = 'LATE'"),
                        Better.DOWN, STAFF_LINK)
                .kpi("absent", "Absent days", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ATT_PERIOD + "AND a.attendance_status = 'ABSENT'"),
                        Better.DOWN, STAFF_LINK)
                .kpi("avg-hours", "Average logged work hours", Unit.HOURS,
                        sql.change(query, "SELECT AVG(a.total_work_minutes / 60.0)" + ATT_PERIOD
                                + "AND a.total_work_minutes > 0"), Better.NEITHER, STAFF_LINK)
                .kpi("overtime", "Approved overtime hours", Unit.HOURS,
                        sql.change(query, "SELECT COALESCE(SUM(CASE WHEN a.overtime_approved = TRUE"
                                + " THEN a.overtime_minutes ELSE 0 END), 0) / 60.0" + ATT_PERIOD),
                        Better.NEITHER, STAFF_LINK)
                .chart("trend", "Daily attendance status", ChartType.LINE, Unit.COUNT,
                        List.of("Present or late", "Absent"),
                        sql.trend(query,
                                "SELECT a.attendance_date, COUNT(*)" + ATT_PERIOD
                                        + "AND a.attendance_status IN ('PRESENT', 'LATE', 'HALF_DAY') GROUP BY a.attendance_date",
                                "SELECT a.attendance_date, COUNT(*)" + ATT_PERIOD
                                        + "AND a.attendance_status = 'ABSENT' GROUP BY a.attendance_date"))
                .chart("status", "Attendance status distribution", ChartType.DONUT, Unit.COUNT, "Records",
                        sql.points(query, "SELECT a.attendance_status, COUNT(*)" + ATT_PERIOD
                                + "GROUP BY a.attendance_status ORDER BY 2 DESC"));
    }

    private void leaves(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("requests", "Leave requests submitted", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LEAVES_PERIOD), Better.NEITHER, LINK)
                .kpi("approved", "Approved", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LEAVES_PERIOD
                                + "AND l.approval_status = 'APPROVED'"), Better.NEITHER, LINK)
                .kpi("rejected", "Rejected", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LEAVES_PERIOD
                                + "AND l.approval_status IN ('REJECTED', 'L1_REJECTED')"), Better.NEITHER, LINK)
                .kpi("days", "Approved leave days", Unit.COUNT,
                        sql.change(query, "SELECT COALESCE(SUM(l.total_days), 0)" + LEAVES_PERIOD
                                + "AND l.approval_status = 'APPROVED'"), Better.NEITHER, LINK)
                .chart("status", "Requests by approval status", ChartType.DONUT, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT l.approval_status, COUNT(*)" + LEAVES_PERIOD
                                + "GROUP BY l.approval_status ORDER BY 2 DESC"))
                .chart("trend", "Leave requests submitted", ChartType.LINE, Unit.COUNT, "Requests",
                        sql.trend(query, "SELECT CAST(l.created_at AS DATE), COUNT(*)" + LEAVES_PERIOD
                                + "GROUP BY CAST(l.created_at AS DATE)"));
    }

    private void payroll(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("runs", "Payroll runs created", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + RUNS + "AND r.created_at >= :from AND r.created_at < :to"),
                        Better.NEITHER, PAYROLL_LINK)
                .kpi("gross", "Aggregate gross payroll", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(r.total_gross, 0)), 0)" + RUNS
                                + "AND r.status <> 'CANCELLED' AND r.created_at >= :from AND r.created_at < :to"),
                        Better.NEITHER, PAYROLL_LINK)
                .kpi("net", "Aggregate net payroll", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(r.total_net, 0)), 0)" + RUNS
                                + "AND r.status <> 'CANCELLED' AND r.created_at >= :from AND r.created_at < :to"),
                        Better.NEITHER, PAYROLL_LINK)
                .kpi("kyc-contractors", "KYC-verified contractors", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + CONTRACTORS
                                + "AND w.status = 'ACTIVE' AND w.kyc_verified = TRUE"), STAFF_LINK)
                .kpi("safety-contractors", "Safety-trained contractors", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + CONTRACTORS
                                + "AND w.status = 'ACTIVE' AND w.safety_training_passed = TRUE"), STAFF_LINK)
                .chart("contractor-categories", "Contractors by trade category", ChartType.BAR, Unit.COUNT, "Workers",
                        sql.points(query, "SELECT COALESCE(w.category, 'General'), COUNT(*)" + CONTRACTORS
                                + "AND w.status = 'ACTIVE' GROUP BY COALESCE(w.category, 'General') ORDER BY 2 DESC"))
                .table("payroll-runs", "Recent society payroll runs",
                        List.of(Column.text("period", "Period"), Column.text("status", "Status"),
                                new Column("employees", "Headcount", Unit.COUNT),
                                new Column("gross", "Gross", Unit.CURRENCY),
                                new Column("net", "Net", Unit.CURRENCY)),
                        sql.rows(query, "SELECT CONCAT(r.payroll_year, '-', r.payroll_month) AS period,"
                                + " r.status AS status, COALESCE(r.employee_count, 0) AS employees,"
                                + " COALESCE(r.total_gross, 0) AS gross, COALESCE(r.total_net, 0) AS net"
                                + RUNS + "ORDER BY r.payroll_year DESC, r.payroll_month DESC LIMIT 100"));
    }
}
