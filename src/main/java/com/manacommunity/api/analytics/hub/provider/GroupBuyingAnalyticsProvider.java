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
 * Community group buying: active deals, tier unlocks, resident orders, savings, refunds and vendor settlements.
 */
@Component
@RequiredArgsConstructor
public class GroupBuyingAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "group-buying", "Group buying", "Commerce",
            "Group deals, target progress, resident orders, savings and vendor settlements",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_GROUP_BUYING, ModuleConstants.MODULE_COMMERCE),
            List.of(
                    PermissionConstants.MANAGE_MARKETPLACE,
                    PermissionConstants.VIEW_COMMERCE_ANALYTICS,
                    PermissionConstants.VIEW_ADMIN),
            List.of(
                    new Page("overview", "Overview", "Deals, participation, orders and gross sales"),
                    new Page("deals", "Deals and targets", "Target reach, categories and active campaigns"),
                    new Page("orders", "Orders and savings", "Orders placed, resident savings and refunds"),
                    new Page("settlements", "Vendor settlements", "Gross sales, commission, tier refunds and payouts")));

    private static final String DEALS = " FROM manacommunity.group_buy_deal d WHERE d.community_id = :communityId ";
    private static final String DEALS_PERIOD = DEALS + "AND d.created_at >= :from AND d.created_at < :to ";
    private static final String ORDERS = " FROM manacommunity.group_buy_order o WHERE o.community_id = :communityId ";
    private static final String ORDERS_PERIOD = ORDERS + "AND o.created_at >= :from AND o.created_at < :to ";
    private static final String SETTLEMENTS = " FROM manacommunity.group_buy_settlement s WHERE s.community_id = :communityId ";
    private static final String SETTLEMENTS_PERIOD = SETTLEMENTS + "AND s.created_at >= :from AND s.created_at < :to ";

    private static final String LINK = "/group-buying";
    private static final String DEALS_LINK = "/group-buying/deals";
    private static final String DEMAND_LINK = "/group-buying/demand-board";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "deals" -> deals(query, report);
            case "orders" -> orders(query, report);
            case "settlements" -> settlements(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("open-deals", "Open and unlocked deals", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + DEALS
                                + "AND d.deal_status IN ('PUBLISHED', 'OPEN', 'TARGET_REACHED', 'PRICE_LOCKED', 'PAYMENT_OPEN')"),
                        DEALS_LINK)
                .kpi("orders", "Orders placed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ORDERS_PERIOD
                                + "AND o.status NOT IN ('CANCELLED', 'REFUNDED')"), Better.UP, LINK)
                .kpi("gross", "Group order value", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(o.total_amount), 0)" + ORDERS_PERIOD
                                + "AND o.status NOT IN ('CANCELLED', 'REFUNDED')"), Better.UP, LINK)
                .kpi("savings", "Resident savings", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(o.savings_amount, 0)"
                                + " + COALESCE(o.tier_price_refund_amount, 0)), 0)" + ORDERS_PERIOD
                                + "AND o.status NOT IN ('CANCELLED', 'REFUNDED')"), Better.UP, DEMAND_LINK)
                .attention("disputed", "Disputed group-buy orders",
                        sql.number(query, "SELECT COUNT(*)" + ORDERS + "AND o.status = 'DISPUTED'"),
                        Severity.WARNING, LINK)
                .chart("trend", "Orders and order value", ChartType.LINE, Unit.COUNT, "Orders",
                        sql.trend(query, "SELECT CAST(o.created_at AS DATE), COUNT(*)" + ORDERS_PERIOD
                                + "AND o.status NOT IN ('CANCELLED', 'REFUNDED') GROUP BY CAST(o.created_at AS DATE)"))
                .chart("deal-status", "Deal status breakdown", ChartType.DONUT, Unit.COUNT, "Deals",
                        sql.points(query, "SELECT d.deal_status, COUNT(*)" + DEALS_PERIOD
                                + "GROUP BY d.deal_status ORDER BY 2 DESC"));
    }

    private void deals(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("created", "Deals launched", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + DEALS_PERIOD + "AND d.deal_status <> 'DRAFT'"),
                        Better.UP, DEALS_LINK)
                .kpi("reached", "Deals reaching target", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + DEALS_PERIOD
                                + "AND d.committed_qty >= d.target_qty AND d.deal_status <> 'CANCELLED'"),
                        Better.UP, DEALS_LINK)
                .kpi("participants", "Total deal participants", Unit.COUNT,
                        sql.change(query, "SELECT COALESCE(SUM(d.current_participants), 0)" + DEALS_PERIOD
                                + "AND d.deal_status <> 'CANCELLED'"), Better.UP, DEALS_LINK)
                .kpi("missed-target", "Expired below target", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + DEALS_PERIOD
                                + "AND d.deal_status IN ('TARGET_NOT_REACHED', 'EXPIRED')"), Better.DOWN, DEALS_LINK)
                .chart("category", "Committed quantity by category", ChartType.BAR, Unit.COUNT, "Units committed",
                        sql.points(query, "SELECT d.category, COALESCE(SUM(d.committed_qty), 0)" + DEALS_PERIOD
                                + "AND d.deal_status <> 'CANCELLED' GROUP BY d.category ORDER BY 2 DESC"))
                .chart("fulfillment", "Deal fulfilment types", ChartType.DONUT, Unit.COUNT, "Deals",
                        sql.points(query, "SELECT COALESCE(CAST(d.fulfillment_type AS VARCHAR), 'PICKUP'), COUNT(*)"
                                + DEALS_PERIOD + "GROUP BY COALESCE(CAST(d.fulfillment_type AS VARCHAR), 'PICKUP') ORDER BY 2 DESC"))
                .table("active-list", "Deals in this period",
                        List.of(Column.text("title", "Deal"), Column.text("category", "Category"),
                                Column.text("status", "Status"),
                                new Column("committed", "Committed", Unit.COUNT),
                                new Column("target", "Target", Unit.COUNT)),
                        sql.rows(query, "SELECT d.title AS title, d.category AS category, d.deal_status AS status,"
                                + " d.committed_qty AS committed, d.target_qty AS target"
                                + DEALS_PERIOD + "ORDER BY d.committed_qty DESC LIMIT 100"));
    }

    private void orders(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("orders", "Confirmed orders", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ORDERS_PERIOD
                                + "AND o.status NOT IN ('PENDING_PAYMENT', 'CANCELLED', 'REFUNDED')"), Better.UP, LINK)
                .kpi("delivered", "Picked up or delivered", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ORDERS_PERIOD
                                + "AND o.status IN ('DELIVERED', 'PICKED_UP')"), Better.UP, LINK)
                .kpi("cancelled", "Cancelled or refunded", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ORDERS_PERIOD
                                + "AND o.status IN ('CANCELLED', 'REFUNDED')"), Better.DOWN, LINK)
                .kpi("refunds", "Order & tier refunds", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(o.refund_amount, 0)"
                                + " + COALESCE(o.tier_price_refund_amount, 0)), 0)" + ORDERS_PERIOD),
                        Better.NEITHER, LINK)
                .chart("status", "Orders by status", ChartType.DONUT, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT o.status, COUNT(*)" + ORDERS_PERIOD + "GROUP BY o.status ORDER BY 2 DESC"))
                .chart("payment", "Orders by payment method", ChartType.BAR, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT COALESCE(o.payment_method, 'UPI'), COUNT(*)" + ORDERS_PERIOD
                                + "GROUP BY COALESCE(o.payment_method, 'UPI') ORDER BY 2 DESC"));
    }

    private void settlements(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("count", "Settlements created", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + SETTLEMENTS_PERIOD), Better.UP, DEALS_LINK)
                .kpi("gross", "Gross settled sales", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(s.gross_sales_amount), 0)" + SETTLEMENTS_PERIOD),
                        Better.UP, DEALS_LINK)
                .kpi("commission", "Platform commission", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(s.platform_commission_amount), 0)" + SETTLEMENTS_PERIOD),
                        Better.NEITHER, DEALS_LINK)
                .kpi("reserve", "Community reserve earned", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(s.community_reserve_amount), 0)" + SETTLEMENTS_PERIOD),
                        Better.UP, DEALS_LINK)
                .kpi("net-payout", "Net vendor payout", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(s.net_vendor_payout), 0)" + SETTLEMENTS_PERIOD),
                        Better.NEITHER, DEALS_LINK)
                .chart("status", "Settlement status", ChartType.DONUT, Unit.COUNT, "Settlements",
                        sql.points(query, "SELECT s.settlement_status, COUNT(*)" + SETTLEMENTS_PERIOD
                                + "GROUP BY s.settlement_status ORDER BY 2 DESC"))
                .table("vendor-payouts", "Vendor settlements",
                        List.of(Column.text("deal", "Deal"), Column.text("vendor", "Vendor"),
                                Column.text("status", "Status"),
                                new Column("gross", "Gross", Unit.CURRENCY),
                                new Column("payout", "Net payout", Unit.CURRENCY)),
                        sql.rows(query, "SELECT s.deal_title AS deal, s.vendor_name AS vendor,"
                                + " s.settlement_status AS status, s.gross_sales_amount AS gross,"
                                + " s.net_vendor_payout AS payout"
                                + SETTLEMENTS_PERIOD + "ORDER BY s.gross_sales_amount DESC LIMIT 100"));
    }
}
