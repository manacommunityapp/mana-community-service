package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsModule;
import com.manacommunity.api.analytics.hub.AnalyticsModule.Page;
import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Better;
import com.manacommunity.api.analytics.hub.AnalyticsReport.ChartType;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Severity;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Unit;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Institution-scoped School ERP Analytics for Education Principals, Coordinators, Accountants, Exam Controllers, and Teachers.
 * Scoped strictly to institutions where {@code :userId} holds an active membership in {@code education_institution_members}
 * (or all community institutions for SUPER_ADMIN/EDUCATION_ADMIN).
 */
@Component
@RequiredArgsConstructor
public class EducationWorkspaceAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "education-workspace", "School ERP analytics", "Workspace",
            "Institution-scoped admissions, student attendance, examinations, holistic progress, surveys and fees",
            AnalyticsModule.Scope.WORKSPACE,
            List.of(),
            List.of(),
            List.of(
                    new Page("overview", "Overview", "Your institutions, active enrollments, admissions pipeline and attendance"),
                    new Page("academics", "Exams, holistic & surveys", "Examinations, report cards, NEP holistic rubrics and feedback surveys"),
                    new Page("finance", "Fees & collections", "Fee billing, verified collections, balances and refunds (finance staff only)")));

    private static final String MY_INST_IDS =
            " (SELECT m.institution_id FROM manacommunity.education_institution_members m"
            + " WHERE m.user_id = :userId AND m.status = 'ACTIVE') ";

    private static final String MY_FINANCE_INST_IDS =
            " (SELECT m.institution_id FROM manacommunity.education_institution_members m"
            + " WHERE m.user_id = :userId AND m.status = 'ACTIVE'"
            + " AND UPPER(m.role) IN ('OWNER','ADMIN','PRINCIPAL','FINANCE_OFFICER','ACCOUNTANT')) ";

    private final AnalyticsSql sql;
    private final JdbcTemplate jdbc;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public boolean canAccess(UserPrincipal principal, AppUser user) {
        if (user == null || user.getId() == null) return false;
        if (user.hasRole("SUPER_ADMIN") || user.hasRole("EDUCATION_ADMIN") || user.hasRole("ADMIN")) return true;
        try {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE user_id = ? AND status = 'ACTIVE'",
                    Integer.class, user.getId());
            return count != null && count > 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "academics" -> academics(query, report);
            case "finance" -> finance(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String att = " FROM manacommunity.education_attendance_records a WHERE a.institution_id IN " + MY_INST_IDS
                + " AND a.attendance_date >= :from AND a.attendance_date < :to ";
        String enq = " FROM manacommunity.education_admission_enquiries q WHERE q.institution_id IN " + MY_INST_IDS
                + " AND q.created_at >= :from AND q.created_at < :to ";
        AnalyticsSql.Change marked = sql.change(query, "SELECT COUNT(*)" + att);
        AnalyticsSql.Change present = sql.change(query, "SELECT COUNT(*)" + att + "AND a.status IN ('PRESENT','LATE')");

        report.kpi("institutions", "Assigned institutions", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM " + MY_INST_IDS + " i"), "/institutions")
                .kpi("students", "Active enrollments", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.education_student_enrollments se WHERE se.institution_id IN "
                                + MY_INST_IDS + " AND se.status = 'ACTIVE'"), "/students")
                .kpi("enquiries", "Admission enquiries", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + enq), Better.UP, "/admissions")
                .kpi("attendance-rate", "Student attendance rate", Unit.PERCENT,
                        AnalyticsSql.percent(present, marked), Better.UP, "/attendance")
                .attention("open-tickets", "Open support tickets",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.education_support_tickets t WHERE t.institution_id IN "
                                + MY_INST_IDS + " AND t.status IN ('OPEN','IN_PROGRESS')"),
                        Severity.WARNING, "/welfare")
                .chart("enquiry-funnel", "Admissions pipeline by stage", ChartType.BAR, Unit.COUNT, "Enquiries",
                        sql.points(query, "SELECT q.status, COUNT(*)" + enq + "GROUP BY q.status ORDER BY 2 DESC"))
                .note("Scoped strictly to institutions where you hold an active staff membership.");
    }

    private void academics(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String exams = " FROM manacommunity.education_examinations ex WHERE ex.institution_id IN " + MY_INST_IDS
                + " AND ex.created_at >= :from AND ex.created_at < :to ";
        String rcs = " FROM manacommunity.education_report_cards rc WHERE rc.institution_id IN " + MY_INST_IDS
                + " AND rc.generated_at >= :from AND rc.generated_at < :to ";
        String holistic = " FROM manacommunity.education_holistic_assessments h WHERE h.institution_id IN " + MY_INST_IDS + " ";
        String surveys = " FROM manacommunity.education_survey_responses sr WHERE sr.institution_id IN " + MY_INST_IDS
                + " AND sr.submitted_at >= :from AND sr.submitted_at < :to ";

        report.kpi("exams", "Examinations created", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + exams), Better.UP, "/exams")
                .kpi("report-cards", "Report cards generated", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + rcs), Better.UP, "/exams")
                .kpi("holistic", "Holistic assessments", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + holistic), "/exams")
                .kpi("survey-responses", "Survey responses", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + surveys), Better.UP, "/communication")
                .chart("holistic-breakdown", "Holistic proficiency levels", ChartType.DONUT, Unit.COUNT, "Assessments",
                        sql.points(query, "SELECT h.proficiency_level, COUNT(*)" + holistic
                                + "GROUP BY h.proficiency_level ORDER BY 2 DESC"));
    }

    private void finance(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String inv = " FROM manacommunity.education_fee_invoices f WHERE f.institution_id IN " + MY_FINANCE_INST_IDS
                + " AND f.status NOT IN ('VOID','REFUNDED') ";
        String pay = " FROM manacommunity.education_fee_payments p WHERE p.institution_id IN " + MY_FINANCE_INST_IDS
                + " AND p.created_at >= :from AND p.created_at < :to ";

        report.kpi("billed", "Net fees billed", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(f.net_amount), 0)" + inv
                                + "AND f.created_at >= :from AND f.created_at < :to"), Better.UP, "/finance")
                .kpi("collected", "Verified collections", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.amount), 0)" + pay + "AND p.status = 'VERIFIED'"),
                        Better.UP, "/finance")
                .kpi("outstanding", "Outstanding balance", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(GREATEST(f.net_amount - f.paid_amount, 0)), 0)" + inv
                                + "AND f.status IN ('ISSUED','PARTIAL')"), "/finance")
                .chart("daily-collections", "Daily verified fee collections", ChartType.LINE, Unit.CURRENCY, "Collected",
                        sql.trend(query, "SELECT CAST(p.created_at AS DATE), COALESCE(SUM(p.amount), 0)" + pay
                                + "AND p.status = 'VERIFIED' GROUP BY CAST(p.created_at AS DATE)"))
                .note("Financial totals are visible only for Owner, Principal, Administrator and Accountant/Finance Officer roles.");
    }
}
