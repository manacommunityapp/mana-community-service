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
import com.manacommunity.api.constants.PermissionConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Executive summary across the society's core domains: resident onboarding, helpdesk & gate operations,
 * maintenance dues & cash flow, and community engagement. Designed as an at-a-glance society scorecard
 * using live JPA tables so figures agree with the individual module pages.
 */
@Component
@RequiredArgsConstructor
public class SummaryAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "summary", "Society executive summary", "Summary",
            "Cross-module health across residents, operations, finance and community engagement",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(),
            List.of(PermissionConstants.VIEW_ADMIN, PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("overview", "Executive summary", "Key metrics across community, operations, finance and engagement"),
                    new Page("operations", "Operations pulse", "Helpdesk backlog, gate traffic and active emergencies"),
                    new Page("financials", "Financial pulse", "Billing, collections, overdue dues and expenses")));

    private static final String USERS = " FROM manacommunity.app_user u WHERE u.community_id = :communityId ";
    private static final String JOINS = " FROM manacommunity.community_join_request j WHERE j.community_id = :communityId ";
    private static final String TICKETS = " FROM manacommunity.helpdesk_ticket t WHERE t.community_id = :communityId ";
    private static final String VISITORS = " FROM manacommunity.visitor_pass v WHERE v.community_id = :communityId ";
    private static final String EMERGENCY = " FROM manacommunity.emergency_incident e"
            + " JOIN manacommunity.app_user u ON u.id = e.user_id WHERE u.community_id = :communityId ";
    private static final String PAID_ON_BILLS = "(SELECT p.reference_id AS bill_id, SUM(p.amount - p.refunded_amount) AS net"
            + " FROM manacommunity.payment_order p WHERE p.community_id = :communityId"
            + " AND p.reference_type = 'MAINTENANCE_BILL' AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')"
            + " GROUP BY p.reference_id)";
    private static final String OVERDUE = " FROM manacommunity.invoice i LEFT JOIN " + PAID_ON_BILLS + " r ON r.bill_id = i.id"
            + " WHERE i.community_id = :communityId AND i.status IN ('UNPAID', 'OVERDUE', 'PARTIAL')"
            + " AND i.due_date < CURRENT_DATE AND i.total_amount > COALESCE(r.net, 0) ";
    private static final String EXPENSES = " FROM manacommunity.society_expense x WHERE x.community_id = :communityId"
            + " AND x.status IN ('APPROVED', 'PAID') ";
    private static final String POSTS = " FROM manacommunity.post f WHERE f.community_id = :communityId AND f.is_deleted = FALSE ";
    private static final String NOTICES = " FROM manacommunity.notice n WHERE n.community_id = :communityId"
            + " AND n.status NOT IN ('DRAFT', 'SCHEDULED') ";
    private static final String EVENTS = " FROM manacommunity.event_community ev WHERE ev.community_id = :communityId ";

    private static final String ADMIN_LINK = "/admin";
    private static final String HELPDESK_LINK = "/helpdesk";
    private static final String FINANCE_LINK = "/finance/billing";
    private static final String VISITORS_LINK = "/visitors";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "operations" -> operations(query, report);
            case "financials" -> financials(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("residents", "Active residents", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + USERS + "AND u.is_active = TRUE"), ADMIN_LINK)
                .kpi("open-tickets", "Unresolved helpdesk tickets", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + TICKETS
                                + "AND t.status IN ('OPEN', 'IN_PROGRESS', 'ON_HOLD')"), HELPDESK_LINK)
                .kpi("overdue-dues", "Overdue maintenance dues", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(GREATEST(i.total_amount - COALESCE(r.net, 0), 0)), 0)"
                                + OVERDUE), FINANCE_LINK)
                .kpi("posts", "Community posts", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + POSTS
                                + "AND f.created_at >= :from AND f.created_at < :to"), Better.UP, "/social")
                .attention("pending-kyc", "Accounts waiting for KYC verification",
                        sql.number(query, "SELECT COUNT(*)" + USERS + "AND u.kyc_status = 'PENDING'"),
                        Severity.WARNING, ADMIN_LINK)
                .attention("pending-joins", "Join requests awaiting review",
                        sql.number(query, "SELECT COUNT(*)" + JOINS + "AND j.status = 'PENDING'"),
                        Severity.WARNING, ADMIN_LINK)
                .attention("active-sos", "Active emergency incidents",
                        sql.number(query, "SELECT COUNT(*)" + EMERGENCY + "AND e.status = 'ACTIVE'"),
                        Severity.CRITICAL, VISITORS_LINK)
                .chart("activity-trend", "Tickets raised and visitor check-ins", ChartType.LINE, Unit.COUNT,
                        List.of("Helpdesk tickets", "Visitor check-ins"),
                        sql.trend(query,
                                "SELECT CAST(t.created_at AS DATE), COUNT(*)" + TICKETS
                                        + "AND t.created_at >= :from AND t.created_at < :to GROUP BY CAST(t.created_at AS DATE)",
                                "SELECT CAST(v.checked_in_at AS DATE), COUNT(*)" + VISITORS
                                        + "AND v.checked_in_at >= :from AND v.checked_in_at < :to GROUP BY CAST(v.checked_in_at AS DATE)"))
                .chart("engagement", "Community content and events published", ChartType.BAR, Unit.COUNT, "Items",
                        sql.points(query, "SELECT m.kind, m.cnt FROM ("
                                + "SELECT 'Posts' AS kind, COUNT(*) AS cnt" + POSTS
                                + "AND f.created_at >= :from AND f.created_at < :to UNION ALL "
                                + "SELECT 'Notices' AS kind, COUNT(*) AS cnt" + NOTICES
                                + "AND n.created_at >= :from AND n.created_at < :to UNION ALL "
                                + "SELECT 'Events' AS kind, COUNT(*) AS cnt" + EVENTS
                                + "AND ev.created_at >= :from AND ev.created_at < :to) m"));
    }

    private void operations(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("raised", "Helpdesk tickets raised", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + TICKETS
                                + "AND t.created_at >= :from AND t.created_at < :to"), Better.DOWN, HELPDESK_LINK)
                .kpi("resolved", "Helpdesk tickets resolved", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + TICKETS
                                + "AND t.resolved_at >= :from AND t.resolved_at < :to"), Better.UP, HELPDESK_LINK)
                .kpi("visitors", "Visitor check-ins", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + VISITORS
                                + "AND v.checked_in_at >= :from AND v.checked_in_at < :to"), Better.NEITHER, VISITORS_LINK)
                .kpi("emergencies", "SOS incidents triggered", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + EMERGENCY
                                + "AND e.triggered_at >= :from AND e.triggered_at < :to"), Better.DOWN, VISITORS_LINK)
                .chart("ticket-priority", "Open backlog by priority", ChartType.DONUT, Unit.COUNT, "Tickets",
                        sql.points(query, "SELECT t.priority, COUNT(*)" + TICKETS
                                + "AND t.status IN ('OPEN', 'IN_PROGRESS', 'ON_HOLD') GROUP BY t.priority ORDER BY 2 DESC"))
                .chart("visitor-types", "Visitor check-ins by pass type", ChartType.BAR, Unit.COUNT, "Check-ins",
                        sql.points(query, "SELECT v.pass_type, COUNT(*)" + VISITORS
                                + "AND v.checked_in_at >= :from AND v.checked_in_at < :to GROUP BY v.pass_type ORDER BY 2 DESC"));
    }

    private void financials(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("billed", "Maintenance billed", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(i.total_amount), 0) FROM manacommunity.invoice i"
                                + " WHERE i.community_id = :communityId AND i.status <> 'CANCELLED'"
                                + " AND i.generated_at >= :from AND i.generated_at < :to"), Better.UP, FINANCE_LINK)
                .kpi("gateway-collected", "App gateway collections", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.amount - p.refunded_amount), 0)"
                                + " FROM manacommunity.payment_order p WHERE p.community_id = :communityId"
                                + " AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')"
                                + " AND p.created_at >= :from AND p.created_at < :to"), Better.UP, "/payments-ops")
                .kpi("overdue", "Overdue maintenance dues", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(GREATEST(i.total_amount - COALESCE(r.net, 0), 0)), 0)"
                                + OVERDUE), FINANCE_LINK)
                .kpi("expenses", "Approved society spending", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(x.amount), 0)" + EXPENSES
                                + "AND COALESCE(x.maker_date, CAST(x.created_at AS DATE)) >= :from"
                                + " AND COALESCE(x.maker_date, CAST(x.created_at AS DATE)) < :to"),
                        Better.DOWN, FINANCE_LINK)
                .chart("expense-categories", "Society spending by category", ChartType.BAR, Unit.CURRENCY, "Amount",
                        sql.points(query, "SELECT x.category, COALESCE(SUM(x.amount), 0)" + EXPENSES
                                + "AND COALESCE(x.maker_date, CAST(x.created_at AS DATE)) >= :from"
                                + " AND COALESCE(x.maker_date, CAST(x.created_at AS DATE)) < :to"
                                + " GROUP BY x.category ORDER BY 2 DESC"))
                .chart("collection-trend", "Daily app gateway net collections", ChartType.LINE, Unit.CURRENCY, "Collected",
                        sql.trend(query, "SELECT CAST(p.created_at AS DATE),"
                                + " COALESCE(SUM(p.amount - p.refunded_amount), 0)"
                                + " FROM manacommunity.payment_order p WHERE p.community_id = :communityId"
                                + " AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')"
                                + " AND p.created_at >= :from AND p.created_at < :to GROUP BY CAST(p.created_at AS DATE)"))
                .note("Summary rolls up app gateway collections and excludes direct offline cheque settlements; open the Society finance module for full cheque reconciliation.");
    }
}
