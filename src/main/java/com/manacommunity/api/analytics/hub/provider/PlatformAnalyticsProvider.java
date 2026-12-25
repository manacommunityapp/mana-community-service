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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Platform-wide super-admin metrics across all onboarded communities: tenant footprint, SaaS plans,
 * recorded business module commissions, payment gateway volume, outbox health, alerts, deployments
 * and DPDP data-rights SLAs. Access is enforced exclusively by {@code Scope.PLATFORM} ({@code SUPER_ADMIN}).
 */
@Component
@RequiredArgsConstructor
public class PlatformAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "platform", "Platform operations", "Platform",
            "Cross-community tenant growth, SaaS billing, module revenue, platform reliability and privacy SLAs",
            AnalyticsModule.Scope.PLATFORM,
            List.of(),
            List.of(),
            List.of(
                    new Page("overview", "Overview", "Active societies, users, join requests and gateway volume"),
                    new Page("revenue", "SaaS and module revenue", "Community subscriptions and daily module commission"),
                    new Page("reliability", "Reliability and deploys", "Outbox events, platform alerts and deployments"),
                    new Page("privacy", "Privacy and data rights", "DPDP data rights and account deletion SLAs"),
                    new Page("education", "Education SaaS", "Multi-school institutions, groups/trusts, students and plan adoption")));

    private static final String COMMUNITIES = " FROM manacommunity.community c ";
    private static final String USERS = " FROM manacommunity.app_user u ";
    private static final String JOINS = " FROM manacommunity.community_join_request j WHERE j.created_at >= :from AND j.created_at < :to ";
    private static final String PAYMENTS = " FROM manacommunity.payment_order p WHERE p.created_at >= :from AND p.created_at < :to ";
    private static final String SUBS = " FROM manacommunity.community_saas_subscription s ";
    private static final String BIZ = " FROM manacommunity.business_module_finance_daily b"
            + " WHERE b.report_date >= :from AND b.report_date < :to ";
    private static final String OUTBOX = " FROM manacommunity.outbox_event o WHERE o.created_at >= :from AND o.created_at < :to ";
    private static final String ALERTS = " FROM manacommunity.platform_alerts a ";
    private static final String DEPLOYS = " FROM manacommunity.platform_deploy_events d WHERE d.started_at >= :from AND d.started_at < :to ";
    private static final String RIGHTS = " FROM manacommunity.data_rights_requests r WHERE r.created_at >= :from AND r.created_at < :to ";
    private static final String DELETIONS = " FROM manacommunity.data_deletion_request d WHERE d.requested_at >= :from AND d.requested_at < :to ";

    private static final String REV_LINK = "/platform/revenue";
    private static final String OPS_LINK = "/platform/ops";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "revenue" -> revenue(query, report);
            case "reliability" -> reliability(query, report);
            case "privacy" -> privacy(query, report);
            case "education" -> education(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("communities", "Active societies", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + COMMUNITIES + "WHERE c.active = TRUE"), OPS_LINK)
                .kpi("active-users", "Active registered users", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + USERS + "WHERE u.is_active = TRUE"), OPS_LINK)
                .kpi("new-users", "New user sign-ups", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + USERS
                                + "WHERE u.created_at >= :from AND u.created_at < :to"), Better.UP, OPS_LINK)
                .kpi("payment-volume", "Successful payment volume", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.amount), 0)" + PAYMENTS
                                + "AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED', 'REFUNDED', 'REFUND_PENDING')"),
                        Better.UP, REV_LINK)
                .attention("open-alerts", "Unresolved critical or high alerts",
                        sql.number(query, "SELECT COUNT(*)" + ALERTS + "WHERE a.resolved_at IS NULL"),
                        Severity.CRITICAL, OPS_LINK)
                .chart("community-types", "Active societies by type", ChartType.DONUT, Unit.COUNT, "Societies",
                        sql.points(query, "SELECT c.type, COUNT(*)" + COMMUNITIES
                                + "WHERE c.active = TRUE GROUP BY c.type ORDER BY 2 DESC"))
                .chart("user-growth", "Daily sign-ups and join requests", ChartType.LINE, Unit.COUNT,
                        List.of("Users", "Join requests"),
                        sql.trend(query,
                                "SELECT CAST(u.created_at AS DATE), COUNT(*)" + USERS
                                        + "WHERE u.created_at >= :from AND u.created_at < :to GROUP BY CAST(u.created_at AS DATE)",
                                "SELECT CAST(j.created_at AS DATE), COUNT(*)" + JOINS
                                        + "GROUP BY CAST(j.created_at AS DATE)"))
                .note("Platform queries exclude tenant-RLS education tables and show cross-society aggregates only.");
    }

    private void revenue(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("active-subs", "Active SaaS subscriptions", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + SUBS + "WHERE s.status IN ('ACTIVE', 'TRIALING')"),
                        REV_LINK)
                .kpi("mrr-equiv", "Recurring SaaS commitment", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(s.recurring_amount"
                                + " / CASE WHEN s.billing_period_months > 0 THEN s.billing_period_months ELSE 1 END), 0)"
                                + SUBS + "WHERE s.status = 'ACTIVE'"), REV_LINK)
                .kpi("commission", "Module commission revenue", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(b.commission_revenue), 0)" + BIZ),
                        Better.UP, REV_LINK)
                .kpi("direct-cost", "Recorded module direct cost", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(b.direct_cost), 0)" + BIZ),
                        Better.DOWN, REV_LINK)
                .attention("past-due", "SaaS subscriptions past due",
                        sql.number(query, "SELECT COUNT(*)" + SUBS + "WHERE s.status = 'PAST_DUE'"),
                        Severity.WARNING, REV_LINK)
                .chart("plans", "Active subscriptions by plan", ChartType.BAR, Unit.COUNT, "Subscriptions",
                        sql.points(query, "SELECT s.plan_name, COUNT(*)" + SUBS
                                + "WHERE s.status IN ('ACTIVE', 'TRIALING') GROUP BY s.plan_name ORDER BY 2 DESC"))
                .chart("by-module", "Net margin by business module", ChartType.BAR, Unit.CURRENCY, "Commission",
                        sql.points(query, "SELECT b.module_code, COALESCE(SUM(b.commission_revenue), 0)" + BIZ
                                + "GROUP BY b.module_code ORDER BY 2 DESC"));
    }

    private void reliability(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("open-alerts", "Open platform alerts", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + ALERTS + "WHERE a.resolved_at IS NULL"), OPS_LINK)
                .kpi("outbox-failed", "Failed outbox events", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + OUTBOX + "AND o.status = 'FAILED'"),
                        Better.DOWN, OPS_LINK)
                .kpi("outbox-pending", "Pending outbox queue", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.outbox_event o WHERE o.status = 'PENDING'"),
                        OPS_LINK)
                .kpi("deploys", "Deploy events recorded", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + DEPLOYS), Better.NEITHER, OPS_LINK)
                .chart("alerts-severity", "Open alerts by severity", ChartType.DONUT, Unit.COUNT, "Alerts",
                        sql.points(query, "SELECT a.severity, COUNT(*)" + ALERTS
                                + "WHERE a.resolved_at IS NULL GROUP BY a.severity ORDER BY 2 DESC"))
                .chart("outbox-status", "Outbox events by status", ChartType.BAR, Unit.COUNT, "Events",
                        sql.points(query, "SELECT o.status, COUNT(*)" + OUTBOX + "GROUP BY o.status ORDER BY 2 DESC"))
                .table("recent-deploys", "Recent service deployments",
                        List.of(Column.text("service", "Service"), Column.text("version", "Version"),
                                Column.text("env", "Environment"), Column.text("status", "Status")),
                        sql.rows(query, "SELECT d.service_name AS service, d.version AS version,"
                                + " d.environment AS env, d.status AS status"
                                + DEPLOYS + "ORDER BY d.started_at DESC LIMIT 100"));
    }

    private void privacy(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("rights-requests", "Data rights requests", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + RIGHTS), Better.NEITHER, OPS_LINK)
                .kpi("open-rights", "Pending data rights requests", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.data_rights_requests r"
                                + " WHERE r.status = 'PENDING'"), OPS_LINK)
                .kpi("deletions", "Deletion requests", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + DELETIONS), Better.NEITHER, OPS_LINK)
                .kpi("pending-deletions", "Open deletion requests", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.data_deletion_request d"
                                + " WHERE d.status = 'PENDING'"), OPS_LINK)
                .chart("right-types", "Data rights requests by type", ChartType.BAR, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT r.right_type, COUNT(*)" + RIGHTS
                                + "GROUP BY r.right_type ORDER BY 2 DESC"))
                .chart("deletion-status", "Deletion request status", ChartType.DONUT, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT d.status, COUNT(*)" + DELETIONS + "GROUP BY d.status ORDER BY 2 DESC"));
    }

    private void education(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("edu-institutions", "Registered institutions", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.education_institutions"), "/education")
                .kpi("edu-verified", "Verified institutions", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.education_institutions WHERE status = 'VERIFIED'"), "/education")
                .kpi("edu-groups", "Active education groups", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.education_groups WHERE status = 'ACTIVE'"), "/education")
                .kpi("edu-subs", "Active school SaaS plans", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.education_institution_subscriptions WHERE status = 'ACTIVE'"), "/education")
                .chart("edu-types", "Institutions by type", ChartType.DONUT, Unit.COUNT, "Institutions",
                        sql.points(query, "SELECT institution_type, COUNT(*) FROM manacommunity.education_institutions GROUP BY institution_type ORDER BY 2 DESC"))
                .chart("edu-plans", "Education subscriptions by plan", ChartType.BAR, Unit.COUNT, "Schools",
                        sql.points(query, "SELECT plan_code, COUNT(*) FROM manacommunity.education_institution_subscriptions WHERE status = 'ACTIVE' GROUP BY plan_code ORDER BY 2 DESC"));
    }
}
