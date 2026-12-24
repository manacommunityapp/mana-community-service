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
 * Society vendors, VMS work orders, local community offers and ad-tech inventory/impressions.
 * Ad-tech monetary fields stored in paise ({@code cost_paise}, {@code minimum_cpm_paise}) are converted
 * to INR ({@code / 100.0}); stub offer settlement and kiosk device tables are omitted.
 */
@Component
@RequiredArgsConstructor
public class VendorsOffersAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "vendors-offers", "Vendors, offers and ads", "Commerce",
            "Society vendors, work orders, neighborhood offers and ad inventory",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_VENDOR_MANAGEMENT, ModuleConstants.MODULE_COMMUNITY_OFFERS),
            List.of(
                    PermissionConstants.VIEW_VENDOR_ANALYTICS,
                    PermissionConstants.MANAGE_VENDORS,
                    PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("vendors", "Vendors", "Registered vendors, approvals and ratings"),
                    new Page("work-orders", "Work orders", "Vendor jobs, completion times and actual costs"),
                    new Page("offers", "Community offers", "Active neighborhood offers, claims and redemptions"),
                    new Page("adtech", "Community ads", "Ad placements, impressions, consented leads and activations")));

    private static final String VENDORS = " FROM manacommunity.vms_vendors v WHERE v.community_id = :communityId ";
    private static final String WORK_ORDERS = " FROM manacommunity.vms_work_orders w WHERE w.community_id = :communityId ";
    private static final String WO_PERIOD = WORK_ORDERS + "AND w.created_at >= :from AND w.created_at < :to ";
    private static final String OFFERS = " FROM manacommunity.co_offer o WHERE o.community_id = :communityId ";
    private static final String CLAIMS = " FROM manacommunity.co_claim c WHERE c.community_id = :communityId ";
    private static final String CLAIMS_PERIOD = CLAIMS + "AND c.claimed_at >= :from AND c.claimed_at < :to ";
    private static final String INVENTORY = " FROM adtech.ad_community_inventory inv WHERE inv.community_id = :communityId ";
    private static final String IMPRESSIONS = " FROM adtech.ad_impressions i"
            + " WHERE i.society_id = CAST(:communityId AS VARCHAR) AND i.fired_at >= :from AND i.fired_at < :to ";
    private static final String AD_LEADS = " FROM adtech.ad_campaign_leads l WHERE l.community_id = :communityId"
            + " AND l.created_at >= :from AND l.created_at < :to ";
    private static final String ACTIVATIONS = " FROM adtech.ad_campaign_activations a WHERE a.community_id = :communityId"
            + " AND a.starts_at >= :from AND a.starts_at < :to ";

    private static final String VENDOR_LINK = "/vendor-admin";
    private static final String OFFERS_LINK = "/deals";
    private static final String ADTECH_LINK = "/adtech";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "vendors" -> vendors(query, report);
            case "work-orders" -> workOrders(query, report);
            case "offers" -> offers(query, report);
            case "adtech" -> adtech(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void vendors(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("approved", "Approved vendors", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + VENDORS + "AND v.status = 'APPROVED'"), VENDOR_LINK)
                .kpi("pending", "Pending vendor applications", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + VENDORS + "AND v.status = 'PENDING'"), VENDOR_LINK)
                .kpi("verified", "Verified vendors", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + VENDORS
                                + "AND v.status = 'APPROVED' AND v.verified = TRUE"), VENDOR_LINK)
                .kpi("avg-rating", "Average vendor rating", Unit.COUNT,
                        sql.number(query, "SELECT COALESCE(ROUND(AVG(v.average_rating), 2), 0)" + VENDORS
                                + "AND v.status = 'APPROVED' AND v.total_ratings > 0"), VENDOR_LINK)
                .attention("pending-approval", "Vendors waiting for verification or approval",
                        sql.number(query, "SELECT COUNT(*)" + VENDORS + "AND v.status = 'PENDING'"),
                        Severity.WARNING, VENDOR_LINK)
                .chart("status", "Vendor account status", ChartType.DONUT, Unit.COUNT, "Vendors",
                        sql.points(query, "SELECT v.status, COUNT(*)" + VENDORS + "GROUP BY v.status ORDER BY 2 DESC"))
                .chart("business-type", "Approved vendors by business type", ChartType.BAR, Unit.COUNT, "Vendors",
                        sql.points(query, "SELECT v.business_type, COUNT(*)" + VENDORS
                                + "AND v.status = 'APPROVED' GROUP BY v.business_type ORDER BY 2 DESC"))
                .table("top-vendors", "Vendors by completed jobs",
                        List.of(Column.text("name", "Business"), Column.text("status", "Status"),
                                new Column("jobs", "Jobs completed", Unit.COUNT),
                                new Column("rating", "Rating", Unit.COUNT)),
                        sql.rows(query, "SELECT v.business_name AS name, v.status AS status,"
                                + " v.total_jobs_completed AS jobs, v.average_rating AS rating"
                                + VENDORS + "ORDER BY v.total_jobs_completed DESC LIMIT 100"));
    }

    private void workOrders(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("created", "Work orders raised", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + WO_PERIOD), Better.UP, VENDOR_LINK)
                .kpi("completed", "Work orders completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + WORK_ORDERS
                                + "AND w.status = 'COMPLETED' AND w.completed_at >= :from AND w.completed_at < :to"),
                        Better.UP, VENDOR_LINK)
                .kpi("open", "Open work orders", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + WORK_ORDERS
                                + "AND w.status IN ('CREATED', 'ASSIGNED', 'ACCEPTED', 'IN_PROGRESS', 'ON_HOLD')"),
                        VENDOR_LINK)
                .kpi("actual-cost", "Recorded actual spend", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(w.actual_cost, 0)), 0)" + WORK_ORDERS
                                + "AND w.status = 'COMPLETED' AND w.completed_at >= :from AND w.completed_at < :to"),
                        Better.DOWN, VENDOR_LINK)
                .kpi("avg-hours", "Average completion time", Unit.HOURS,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (w.completed_at - w.started_at)) / 3600.0)"
                                + WORK_ORDERS + "AND w.status = 'COMPLETED' AND w.started_at IS NOT NULL"
                                + " AND w.completed_at >= :from AND w.completed_at < :to"), Better.DOWN, null)
                .chart("type", "Work orders by type", ChartType.BAR, Unit.COUNT, "Work orders",
                        sql.points(query, "SELECT w.type, COUNT(*)" + WO_PERIOD + "GROUP BY w.type ORDER BY 2 DESC"))
                .chart("priority", "Work orders by priority", ChartType.DONUT, Unit.COUNT, "Work orders",
                        sql.points(query, "SELECT w.priority, COUNT(*)" + WO_PERIOD + "GROUP BY w.priority ORDER BY 2 DESC"));
    }

    private void offers(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change claimed = sql.change(query, "SELECT COUNT(*)" + CLAIMS_PERIOD);
        AnalyticsSql.Change redeemed = sql.change(query,
                "SELECT COUNT(*)" + CLAIMS + "AND c.redeemed_at >= :from AND c.redeemed_at < :to");
        report.kpi("active-offers", "Active community offers", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + OFFERS
                                + "AND o.active = TRUE AND o.valid_until >= CURRENT_DATE"), OFFERS_LINK)
                .kpi("claims", "Vouchers claimed", Unit.COUNT, claimed, Better.UP, OFFERS_LINK)
                .kpi("redeemed", "Vouchers redeemed", Unit.COUNT, redeemed, Better.UP, OFFERS_LINK)
                .kpi("rate", "Redemption rate", Unit.PERCENT, AnalyticsSql.percent(redeemed, claimed),
                        Better.UP, OFFERS_LINK)
                .chart("trend", "Claims and redemptions", ChartType.LINE, Unit.COUNT,
                        List.of("Claimed", "Redeemed"),
                        sql.trend(query,
                                "SELECT CAST(c.claimed_at AS DATE), COUNT(*)" + CLAIMS_PERIOD
                                        + "GROUP BY CAST(c.claimed_at AS DATE)",
                                "SELECT CAST(c.redeemed_at AS DATE), COUNT(*)" + CLAIMS
                                        + "AND c.redeemed_at >= :from AND c.redeemed_at < :to GROUP BY CAST(c.redeemed_at AS DATE)"))
                .chart("deal-type", "Active offers by type", ChartType.BAR, Unit.COUNT, "Offers",
                        sql.points(query, "SELECT o.deal_type, COUNT(*)" + OFFERS
                                + "AND o.active = TRUE GROUP BY o.deal_type ORDER BY 2 DESC"))
                .note("Offer settlement and market-day stubs are omitted as they are not recorded.");
    }

    private void adtech(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change totalImps = sql.change(query, "SELECT COUNT(*)" + IMPRESSIONS);
        AnalyticsSql.Change viewableImps = sql.change(query,
                "SELECT COUNT(*)" + IMPRESSIONS + "AND i.viewable = TRUE");
        report.kpi("placements", "Approved ad placements", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + INVENTORY
                                + "AND inv.participation_status = 'APPROVED'"), ADTECH_LINK)
                .kpi("impressions", "Ad impressions", Unit.COUNT, totalImps, Better.UP, ADTECH_LINK)
                .kpi("viewable", "Viewable rate", Unit.PERCENT, AnalyticsSql.percent(viewableImps, totalImps),
                        Better.UP, ADTECH_LINK)
                .kpi("ad-value", "Impression spend (INR)", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(i.cost_paise), 0) / 100.0" + IMPRESSIONS),
                        Better.UP, ADTECH_LINK)
                .kpi("leads", "Consented campaign leads", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + AD_LEADS + "AND l.consent_to_contact = TRUE"),
                        Better.UP, ADTECH_LINK)
                .chart("impressions-trend", "Daily impressions", ChartType.LINE, Unit.COUNT, "Impressions",
                        sql.trend(query, "SELECT CAST(i.fired_at AS DATE), COUNT(*)" + IMPRESSIONS
                                + "GROUP BY CAST(i.fired_at AS DATE)"))
                .chart("activations", "On-ground activations by type", ChartType.BAR, Unit.COUNT, "Activations",
                        sql.points(query, "SELECT a.activation_type, COUNT(*)" + ACTIVATIONS
                                + "GROUP BY a.activation_type ORDER BY 2 DESC"))
                .note("AdTech cost fields stored in paise are divided by 100 to display INR. Kiosk inventory without device heartbeats is excluded.");
    }
}
