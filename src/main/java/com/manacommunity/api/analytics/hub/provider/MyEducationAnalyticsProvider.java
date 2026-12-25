package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsModule;
import com.manacommunity.api.analytics.hub.AnalyticsModule.Page;
import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Better;
import com.manacommunity.api.analytics.hub.AnalyticsReport.ChartType;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Unit;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Personal education analytics for parents (linked children) and students (own student account).
 * Strictly scoped to {@code :userId}.
 */
@Component
@RequiredArgsConstructor
public class MyEducationAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "my-education", "My education & children", "Personal",
            "Attendance rate, report cards, holistic progress and school fee balance for you or your children",
            AnalyticsModule.Scope.PERSONAL,
            List.of(),
            List.of(),
            List.of(
                    new Page("overview", "Overview", "Linked students, attendance rate, report cards and fee dues"),
                    new Page("progress", "Academic & holistic progress", "Exam averages and NEP holistic proficiency breakdown")));

    private static final String MY_STUDENTS =
            " (SELECT g.student_id FROM manacommunity.education_student_guardians g"
            + " WHERE g.guardian_user_id = :userId AND g.status = 'ACTIVE'"
            + " UNION SELECT sa.student_id FROM manacommunity.education_student_accounts sa"
            + " WHERE sa.user_id = :userId) ";

    private static final String ATT =
            " FROM manacommunity.education_attendance_records a"
            + " WHERE a.student_id IN " + MY_STUDENTS
            + " AND a.attendance_date >= :from AND a.attendance_date < :to ";

    private static final String INVOICES =
            " FROM manacommunity.education_fee_invoices f"
            + " WHERE f.student_id IN " + MY_STUDENTS
            + " AND f.status NOT IN ('VOID', 'REFUNDED') ";

    private static final String REPORTS =
            " FROM manacommunity.education_report_cards r"
            + " WHERE r.student_id IN " + MY_STUDENTS + " AND r.status = 'PUBLISHED' ";

    private static final String HOLISTIC =
            " FROM manacommunity.education_holistic_assessments h"
            + " WHERE h.student_id IN " + MY_STUDENTS + " ";

    private static final String EDU_LINK = "/education";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "progress" -> progress(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change marked = sql.change(query, "SELECT COUNT(*)" + ATT);
        AnalyticsSql.Change present = sql.change(query, "SELECT COUNT(*)" + ATT + "AND a.status IN ('PRESENT', 'LATE')");
        report.kpi("students", "Linked students", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM " + MY_STUDENTS + " s"), EDU_LINK)
                .kpi("attendance-rate", "Attendance rate", Unit.PERCENT,
                        AnalyticsSql.percent(present, marked), Better.UP, EDU_LINK)
                .kpi("report-cards", "Published report cards", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + REPORTS), EDU_LINK)
                .kpi("fee-balance", "Outstanding school fees", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(GREATEST(f.net_amount - f.paid_amount, 0)), 0)" + INVOICES),
                        EDU_LINK)
                .chart("attendance-trend", "Daily attendance records", ChartType.LINE, Unit.COUNT,
                        List.of("Present", "Absent"),
                        sql.trend(query,
                                "SELECT a.attendance_date, COUNT(*)" + ATT + "AND a.status IN ('PRESENT', 'LATE') GROUP BY a.attendance_date",
                                "SELECT a.attendance_date, COUNT(*)" + ATT + "AND a.status = 'ABSENT' GROUP BY a.attendance_date"))
                .note("Includes only students linked to your guardian or student account.");
    }

    private void progress(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("report-cards", "Published report cards", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + REPORTS), EDU_LINK)
                .kpi("holistic-count", "Holistic assessments", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + HOLISTIC), EDU_LINK)
                .chart("holistic-levels", "Holistic proficiency distribution", ChartType.DONUT, Unit.COUNT, "Assessments",
                        sql.points(query, "SELECT h.proficiency_level, COUNT(*)" + HOLISTIC
                                + "GROUP BY h.proficiency_level ORDER BY 2 DESC"))
                .note("Holistic rubrics cover Cognitive, Socio-Emotional, Physical, Arts, Ethics and Life Skills domains.");
    }
}
