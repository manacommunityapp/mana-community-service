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
 * Society property listings and CPOS CRM sales pipeline, activities and broker commissions.
 * Commission payout settlement fields ({@code PAID}, {@code paid_at}, {@code gl_voucher_number}) are not
 * populated by current endpoints and are omitted alongside non-persisted CPOS/FM dashboard stubs.
 */
@Component
@RequiredArgsConstructor
public class PropertyCrmAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "property-crm", "Property and CRM", "Business",
            "Property listings, sales leads, follow-up activities and broker commissions",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_CPOS),
            List.of(PermissionConstants.VIEW_ADMIN, PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("overview", "Overview", "Listings, CRM leads, pipeline value and brokers"),
                    new Page("listings", "Property listings", "Rent, sale and PG units posted in the society"),
                    new Page("pipeline", "CRM pipeline", "Lead stages, sources, approvals and call outcomes"),
                    new Page("brokers", "Brokers and commissions", "Active channel partners and pending commissions")));

    private static final String LISTINGS = " FROM manacommunity.property_listing p WHERE p.community_id = :communityId ";
    private static final String LISTINGS_PERIOD = LISTINGS + "AND p.created_at >= :from AND p.created_at < :to ";
    private static final String LEADS = " FROM manacommunity.cpos_crm_lead l WHERE l.community_id = :communityId AND l.is_deleted = FALSE ";
    private static final String LEADS_PERIOD = LEADS + "AND l.created_at >= :from AND l.created_at < :to ";
    private static final String ACTIVITIES = " FROM manacommunity.cpos_crm_activity a"
            + " JOIN manacommunity.cpos_crm_lead l ON l.id = a.lead_id WHERE l.community_id = :communityId"
            + " AND l.is_deleted = FALSE AND a.created_at >= :from AND a.created_at < :to ";
    private static final String BROKERS = " FROM manacommunity.cpos_broker b WHERE b.community_id = :communityId ";
    private static final String COMMISSIONS = " FROM manacommunity.cpos_broker_commission c"
            + " JOIN manacommunity.cpos_crm_lead l ON l.id = c.lead_id WHERE l.community_id = :communityId ";

    private static final String CRM_LINK = "/cpos/crm";
    private static final String LEADS_LINK = "/cpos/crm/leads";
    private static final String BROKERS_LINK = "/cpos/crm/brokers";
    private static final String PROPS_LINK = "/cpos/properties";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "listings" -> listings(query, report);
            case "pipeline" -> pipeline(query, report);
            case "brokers" -> brokers(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("active-listings", "Active property listings", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + LISTINGS + "AND p.status = 'ACTIVE'"), PROPS_LINK)
                .kpi("leads", "New CRM leads", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LEADS_PERIOD), Better.UP, LEADS_LINK)
                .kpi("pipeline-lakhs", "Pipeline budget (INR Lakhs)", Unit.COUNT,
                        sql.change(query, "SELECT COALESCE(SUM(l.budget_lakhs), 0)" + LEADS_PERIOD),
                        Better.UP, CRM_LINK)
                .kpi("active-brokers", "Active brokers", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + BROKERS + "AND b.is_active = TRUE"), BROKERS_LINK)
                .attention("pending-approvals", "CRM deal approvals waiting review",
                        sql.number(query, "SELECT COUNT(*)" + LEADS + "AND l.approval_status IN ('PENDING', 'PENDING_APPROVAL')"),
                        Severity.WARNING, "/cpos/crm/approvals")
                .chart("trend", "New listings and CRM leads", ChartType.LINE, Unit.COUNT,
                        List.of("Listings", "CRM leads"),
                        sql.trend(query,
                                "SELECT CAST(p.created_at AS DATE), COUNT(*)" + LISTINGS_PERIOD
                                        + "GROUP BY CAST(p.created_at AS DATE)",
                                "SELECT CAST(l.created_at AS DATE), COUNT(*)" + LEADS_PERIOD
                                        + "GROUP BY CAST(l.created_at AS DATE)"))
                .chart("lead-stage", "Leads by stage", ChartType.BAR, Unit.COUNT, "Leads",
                        sql.points(query, "SELECT l.stage, COUNT(*)" + LEADS + "GROUP BY l.stage ORDER BY 2 DESC"))
                .note("Figures reflect live property_listing and CPOS CRM tables; legacy CPOS alias endpoints without persistence are excluded.");
    }

    private void listings(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("posted", "Listings posted", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LISTINGS_PERIOD), Better.UP, PROPS_LINK)
                .kpi("active", "Active listings", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + LISTINGS + "AND p.status = 'ACTIVE'"), PROPS_LINK)
                .kpi("closed", "Closed listings", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + LISTINGS + "AND p.status = 'CLOSED'"), PROPS_LINK)
                .kpi("avg-area", "Average area (sq ft)", Unit.COUNT,
                        sql.number(query, "SELECT COALESCE(ROUND(AVG(p.area_sqft), 0), 0)" + LISTINGS
                                + "AND p.area_sqft IS NOT NULL"), PROPS_LINK)
                .chart("kind", "Listings by category", ChartType.DONUT, Unit.COUNT, "Listings",
                        sql.points(query, "SELECT p.kind, COUNT(*)" + LISTINGS + "GROUP BY p.kind ORDER BY 2 DESC"))
                .chart("furnishing", "Listings by furnishing", ChartType.BAR, Unit.COUNT, "Listings",
                        sql.points(query, "SELECT COALESCE(p.furnishing, 'Unspecified'), COUNT(*)" + LISTINGS
                                + "GROUP BY COALESCE(p.furnishing, 'Unspecified') ORDER BY 2 DESC"))
                .table("summary-by-kind", "Listing summary by kind and status",
                        List.of(Column.text("kind", "Kind"), Column.text("status", "Status"),
                                new Column("listings", "Listings", Unit.COUNT),
                                new Column("avg_price", "Average price", Unit.CURRENCY)),
                        sql.rows(query, "SELECT p.kind AS kind, p.status AS status, COUNT(*) AS listings,"
                                + " ROUND(AVG(p.price), 2) AS avg_price"
                                + LISTINGS + "GROUP BY p.kind, p.status ORDER BY listings DESC LIMIT 100"));
    }

    private void pipeline(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("open-leads", "Active CRM leads", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + LEADS), LEADS_LINK)
                .kpi("activities", "Sales touches logged", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ACTIVITIES), Better.UP, CRM_LINK)
                .kpi("connected-calls", "Connected calls", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ACTIVITIES
                                + "AND a.activity_type = 'CALL' AND a.call_outcome = 'CONNECTED'"),
                        Better.UP, CRM_LINK)
                .kpi("avg-days", "Average age of lead (days)", Unit.COUNT,
                        sql.number(query, "SELECT COALESCE(ROUND(AVG(l.days_total), 1), 0)" + LEADS), LEADS_LINK)
                .chart("source", "Leads by source", ChartType.DONUT, Unit.COUNT, "Leads",
                        sql.points(query, "SELECT l.source, COUNT(*)" + LEADS_PERIOD + "GROUP BY l.source ORDER BY 2 DESC"))
                .chart("activity-type", "Activities by type", ChartType.BAR, Unit.COUNT, "Activities",
                        sql.points(query, "SELECT a.activity_type, COUNT(*)" + ACTIVITIES
                                + "GROUP BY a.activity_type ORDER BY 2 DESC"));
    }

    private void brokers(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("active", "Active brokers", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + BROKERS + "AND b.is_active = TRUE"), BROKERS_LINK)
                .kpi("commissions-count", "Commission claims logged", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + COMMISSIONS
                                + "AND c.created_at >= :from AND c.created_at < :to"), Better.UP, BROKERS_LINK)
                .kpi("pending-lakhs", "Pending commission (INR Lakhs)", Unit.COUNT,
                        sql.number(query, "SELECT COALESCE(SUM(c.commission_lakhs), 0)" + COMMISSIONS
                                + "AND c.status = 'PENDING'"), BROKERS_LINK)
                .kpi("approved-lakhs", "Approved commission (INR Lakhs)", Unit.COUNT,
                        sql.number(query, "SELECT COALESCE(SUM(c.commission_lakhs), 0)" + COMMISSIONS
                                + "AND c.status = 'APPROVED'"), BROKERS_LINK)
                .chart("commission-status", "Commissions by status", ChartType.DONUT, Unit.COUNT, "Claims",
                        sql.points(query, "SELECT c.status, COUNT(*)" + COMMISSIONS + "GROUP BY c.status ORDER BY 2 DESC"))
                .table("broker-list", "Brokers and commission activity",
                        List.of(Column.text("broker", "Broker"), Column.text("firm", "Firm"),
                                new Column("rate", "Rate %", Unit.PERCENT),
                                new Column("claims", "Claims", Unit.COUNT)),
                        sql.rows(query, "SELECT b.broker_name AS broker, COALESCE(b.firm_name, '-') AS firm,"
                                + " b.commission_rate AS rate, COUNT(c.id) AS claims"
                                + " FROM manacommunity.cpos_broker b"
                                + " LEFT JOIN manacommunity.cpos_broker_commission c ON c.broker_id = b.id"
                                + " WHERE b.community_id = :communityId"
                                + " GROUP BY b.id, b.broker_name, b.firm_name, b.commission_rate"
                                + " ORDER BY claims DESC LIMIT 100"))
                .note("Broker payout settlement details (paid date, voucher and payment reference) are not recorded yet and are excluded.");
    }
}
