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
 * Community education institutions, student admissions and attendance, fee collections and academy workshops.
 * Scoped strictly to {@code :communityId} in agreement with fail-closed tenant RLS on {@code education_*} tables.
 * Individual student names and personal guardian details are omitted.
 */
@Component
@RequiredArgsConstructor
public class EducationAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "education", "Education and academy", "Community",
            "Institutions, admissions, student attendance, fees and academy programs",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_EDUCATION, ModuleConstants.MODULE_ACADEMY),
            List.of(PermissionConstants.VIEW_ADMIN, PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("overview", "Overview", "Verified institutions, active students, enquiries and academy"),
                    new Page("admissions", "Admissions and attendance", "Enquiry pipeline, student attendance and support tickets"),
                    new Page("fees", "Fee collection", "Fee invoices, verified payments and refunds"),
                    new Page("academy", "Academy workshops", "Program capacity, enrollments and fees collected")));

    private static final String INST = " FROM manacommunity.education_institutions i WHERE i.community_id = :communityId ";
    private static final String ENROLLS = " FROM manacommunity.education_student_enrollments se"
            + " WHERE se.community_id = :communityId ";
    private static final String ATT = " FROM manacommunity.education_attendance_records a"
            + " WHERE a.community_id = :communityId AND a.attendance_date >= :from AND a.attendance_date < :to ";
    private static final String ENQ = " FROM manacommunity.education_admission_enquiries q"
            + " WHERE q.community_id = :communityId ";
    private static final String ENQ_PERIOD = ENQ + "AND q.created_at >= :from AND q.created_at < :to ";
    private static final String TICKETS = " FROM manacommunity.education_support_tickets t"
            + " WHERE t.community_id = :communityId ";
    private static final String INVOICES = " FROM manacommunity.education_fee_invoices f"
            + " WHERE f.community_id = :communityId AND f.status NOT IN ('VOID', 'REFUNDED') ";
    private static final String PAYMENTS = " FROM manacommunity.education_fee_payments p"
            + " WHERE p.community_id = :communityId AND p.created_at >= :from AND p.created_at < :to ";
    private static final String REFUNDS = " FROM manacommunity.education_fee_refunds r"
            + " WHERE r.community_id = :communityId AND r.created_at >= :from AND r.created_at < :to ";
    private static final String ACADEMY_PROG = " FROM manacommunity.academy_program ap WHERE ap.community_id = :communityId ";
    private static final String ACADEMY_ENR = " FROM manacommunity.academy_enrollment ae"
            + " JOIN manacommunity.academy_program ap ON ap.id = ae.program_id"
            + " WHERE ap.community_id = :communityId AND ae.enrolled_at >= :from AND ae.enrolled_at < :to ";

    private static final String EDU_LINK = "/education";
    private static final String ACADEMY_LINK = "/academy";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "admissions" -> admissions(query, report);
            case "fees" -> fees(query, report);
            case "academy" -> academy(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("institutions", "Verified institutions", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + INST + "AND i.status = 'VERIFIED'"), EDU_LINK)
                .kpi("students", "Active student enrollments", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + ENROLLS + "AND se.status = 'ACTIVE'"), EDU_LINK)
                .kpi("enquiries", "Admission enquiries", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ENQ_PERIOD), Better.UP, EDU_LINK)
                .kpi("academy-programs", "Open academy workshops", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + ACADEMY_PROG
                                + "AND ap.status IN ('OPEN', 'UPCOMING', 'FULL')"), ACADEMY_LINK)
                .attention("pending-inst", "Institutions waiting for verification",
                        sql.number(query, "SELECT COUNT(*)" + INST + "AND i.status = 'PENDING_VERIFICATION'"),
                        Severity.INFO, EDU_LINK)
                .attention("open-tickets", "Open education support tickets",
                        sql.number(query, "SELECT COUNT(*)" + TICKETS + "AND t.status IN ('OPEN', 'IN_PROGRESS')"),
                        Severity.WARNING, EDU_LINK)
                .chart("inst-types", "Institutions by type", ChartType.DONUT, Unit.COUNT, "Institutions",
                        sql.points(query, "SELECT i.institution_type, COUNT(*)" + INST
                                + "GROUP BY i.institution_type ORDER BY 2 DESC"))
                .chart("academy-trend", "Enquiries and academy sign-ups", ChartType.LINE, Unit.COUNT,
                        List.of("Admission enquiries", "Academy enrollments"),
                        sql.trend(query,
                                "SELECT CAST(q.created_at AS DATE), COUNT(*)" + ENQ_PERIOD
                                        + "GROUP BY CAST(q.created_at AS DATE)",
                                "SELECT CAST(ae.enrolled_at AS DATE), COUNT(*)" + ACADEMY_ENR
                                        + "AND ae.status <> 'CANCELLED' GROUP BY CAST(ae.enrolled_at AS DATE)"));
    }

    private void admissions(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change marked = sql.change(query, "SELECT COUNT(*)" + ATT);
        AnalyticsSql.Change present = sql.change(query,
                "SELECT COUNT(*)" + ATT + "AND a.status IN ('PRESENT', 'LATE')");
        report.kpi("enquiries", "Admission enquiries", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ENQ_PERIOD), Better.UP, EDU_LINK)
                .kpi("admitted", "Enquiries admitted", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ENQ_PERIOD + "AND q.status = 'ADMITTED'"),
                        Better.UP, EDU_LINK)
                .kpi("attendance-rate", "Student attendance rate", Unit.PERCENT,
                        AnalyticsSql.percent(present, marked), Better.UP, EDU_LINK)
                .kpi("tickets", "Support tickets opened", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + TICKETS
                                + "AND t.created_at >= :from AND t.created_at < :to"), Better.DOWN, EDU_LINK)
                .chart("enquiry-status", "Admissions funnel", ChartType.BAR, Unit.COUNT, "Enquiries",
                        sql.points(query, "SELECT q.status, COUNT(*)" + ENQ_PERIOD + "GROUP BY q.status ORDER BY 2 DESC"))
                .chart("enquiry-source", "Enquiries by source", ChartType.DONUT, Unit.COUNT, "Enquiries",
                        sql.points(query, "SELECT q.source, COUNT(*)" + ENQ_PERIOD + "GROUP BY q.source ORDER BY 2 DESC"))
                .note("Student identities and contact numbers are excluded; only aggregate cohort metrics are shown.");
    }

    private void fees(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("billed", "Net fees billed", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(f.net_amount), 0)" + INVOICES
                                + "AND f.created_at >= :from AND f.created_at < :to"), Better.UP, EDU_LINK)
                .kpi("collected", "Verified fee collections", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.amount), 0)" + PAYMENTS
                                + "AND p.status = 'VERIFIED'"), Better.UP, EDU_LINK)
                .kpi("outstanding", "Outstanding fee balance", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(GREATEST(f.net_amount - f.paid_amount, 0)), 0)"
                                + INVOICES + "AND f.status IN ('ISSUED', 'PARTIAL')"), EDU_LINK)
                .kpi("refunds", "Approved or paid refunds", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(r.amount), 0)" + REFUNDS
                                + "AND r.status IN ('APPROVED', 'PAID')"), Better.DOWN, EDU_LINK)
                .chart("payment-method", "Verified collections by method", ChartType.DONUT, Unit.CURRENCY, "Amount",
                        sql.points(query, "SELECT p.method, COALESCE(SUM(p.amount), 0)" + PAYMENTS
                                + "AND p.status = 'VERIFIED' GROUP BY p.method ORDER BY 2 DESC"))
                .chart("collection-trend", "Daily verified collections", ChartType.LINE, Unit.CURRENCY, "Collected",
                        sql.trend(query, "SELECT CAST(p.created_at AS DATE), COALESCE(SUM(p.amount), 0)" + PAYMENTS
                                + "AND p.status = 'VERIFIED' GROUP BY CAST(p.created_at AS DATE)"));
    }

    private void academy(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("programs", "Academy programs created", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ACADEMY_PROG
                                + "AND ap.created_at >= :from AND ap.created_at < :to"), Better.UP, ACADEMY_LINK)
                .kpi("enrollments", "Workshop enrollments", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ACADEMY_ENR + "AND ae.status <> 'CANCELLED'"),
                        Better.UP, ACADEMY_LINK)
                .kpi("completed", "Completed / attended", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ACADEMY_ENR
                                + "AND ae.status IN ('ATTENDED', 'COMPLETED')"), Better.UP, ACADEMY_LINK)
                .kpi("revenue", "Program fees paid", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(ae.amount_paid, 0)), 0)" + ACADEMY_ENR
                                + "AND ae.status <> 'CANCELLED'"), Better.UP, ACADEMY_LINK)
                .chart("categories", "Active programs by category", ChartType.BAR, Unit.COUNT, "Programs",
                        sql.points(query, "SELECT ap.category, COUNT(*)" + ACADEMY_PROG
                                + "GROUP BY ap.category ORDER BY 2 DESC"))
                .table("programs-list", "Workshop enrollments by program",
                        List.of(Column.text("title", "Program"), Column.text("category", "Category"),
                                Column.text("status", "Status"),
                                new Column("enrolled", "Enrolled", Unit.COUNT),
                                new Column("seats", "Max seats", Unit.COUNT)),
                        sql.rows(query, "SELECT ap.title AS title, ap.category AS category, ap.status AS status,"
                                + " ap.enrolled_count AS enrolled, ap.max_seats AS seats"
                                + ACADEMY_PROG + "ORDER BY ap.enrolled_count DESC LIMIT 100"));
    }
}
