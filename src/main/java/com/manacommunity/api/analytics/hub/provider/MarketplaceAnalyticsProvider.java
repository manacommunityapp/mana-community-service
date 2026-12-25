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
 * Society marketplace (resident listings and peer orders) alongside shared commerce checkout orders and settlements.
 * Resident peer orders ({@code marketplace_orders}) and commerce checkout orders ({@code commerce_order}) are kept
 * strictly separate so neither figure double-counts transactions. Dead {@code commerce_refunds}, unpopulated
 * {@code marketplace_order_status_history}, and unscoped {@code jewellery_*} tables are omitted.
 */
@Component
@RequiredArgsConstructor
public class MarketplaceAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "marketplace", "Marketplace and commerce", "Commerce",
            "Resident listings, peer-to-peer orders, commerce checkout and vendor settlements",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_MARKETPLACE, ModuleConstants.MODULE_COMMERCE),
            List.of(
                    PermissionConstants.MANAGE_MARKETPLACE,
                    PermissionConstants.VIEW_COMMERCE_ANALYTICS,
                    PermissionConstants.MANAGE_COMMERCE_ORDERS),
            List.of(
                    new Page("overview", "Overview", "Listings, peer orders and commerce checkouts"),
                    new Page("listings", "Resident listings", "Active items, categories and transaction modes"),
                    new Page("p2p-orders", "Peer orders", "Resident-to-resident order volume and delivery modes"),
                    new Page("commerce", "Commerce checkout", "Channel orders, escrow holds and settlements")));

    private static final String LISTINGS = " FROM manacommunity.marketplace_listings l WHERE l.community_id = :communityId ";
    private static final String LISTINGS_PERIOD = LISTINGS + "AND l.created_at >= :from AND l.created_at < :to ";
    private static final String P2P = " FROM manacommunity.marketplace_orders o WHERE o.community_id = :communityId ";
    private static final String P2P_PERIOD = P2P + "AND o.created_at >= :from AND o.created_at < :to ";
    private static final String CO = " FROM manacommunity.commerce_order c WHERE c.community_id = :communityId ";
    private static final String CO_PERIOD = CO + "AND c.created_at >= :from AND c.created_at < :to ";
    private static final String SETTLEMENTS = " FROM manacommunity.commerce_settlement s WHERE s.community_id = :communityId ";

    private static final String LINK = "/marketplace";
    private static final String COMMERCE_LINK = "/marketplace/group-orders";
    private static final String VENDOR_LINK = "/vendor-admin";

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
            case "p2p-orders" -> p2pOrders(query, report);
            case "commerce" -> commerce(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("active-listings", "Active resident listings", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + LISTINGS + "AND l.status = 'ACTIVE'"), LINK)
                .kpi("p2p-orders", "Peer marketplace orders", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + P2P_PERIOD + "AND o.status NOT IN ('CANCELLED', 'REFUNDED')"),
                        Better.UP, LINK)
                .kpi("p2p-volume", "Peer order value", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(o.total_amount), 0)" + P2P_PERIOD
                                + "AND o.status NOT IN ('CANCELLED', 'REFUNDED')"),
                        Better.UP, LINK)
                .kpi("commerce-orders", "Commerce checkout orders", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + CO_PERIOD + "AND c.status NOT IN ('CANCELLED', 'REFUNDED')"),
                        Better.UP, COMMERCE_LINK)
                .attention("disputed-commerce", "Commerce orders in dispute or failed delivery",
                        sql.number(query, "SELECT COUNT(*)" + CO + "AND c.status IN ('DISPUTED', 'DELIVERY_FAILED')"),
                        Severity.WARNING, VENDOR_LINK)
                .chart("order-trend", "Peer and commerce orders", ChartType.LINE, Unit.COUNT,
                        List.of("Peer orders", "Commerce orders"),
                        sql.trend(query,
                                "SELECT CAST(o.created_at AS DATE), COUNT(*)" + P2P_PERIOD
                                        + "AND o.status NOT IN ('CANCELLED', 'REFUNDED') GROUP BY CAST(o.created_at AS DATE)",
                                "SELECT CAST(c.created_at AS DATE), COUNT(*)" + CO_PERIOD
                                        + "AND c.status NOT IN ('CANCELLED', 'REFUNDED') GROUP BY CAST(c.created_at AS DATE)"))
                .chart("listing-categories", "New listings by category", ChartType.BAR, Unit.COUNT, "Listings",
                        sql.points(query, "SELECT l.category, COUNT(*)" + LISTINGS_PERIOD
                                + "GROUP BY l.category ORDER BY 2 DESC"))
                .note("Peer marketplace orders and commerce checkout orders are reported separately and never summed together. Community jewellery records have no society scope and are omitted.");
    }

    private void listings(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("posted", "Listings posted", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LISTINGS_PERIOD + "AND l.status <> 'DELETED'"), Better.UP, LINK)
                .kpi("active", "Active now", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + LISTINGS + "AND l.status = 'ACTIVE'"), LINK)
                .kpi("sold", "Marked sold", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LISTINGS_PERIOD + "AND l.status = 'SOLD'"), Better.UP, LINK)
                .kpi("median-value", "Average asking price", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(AVG(l.price), 0)" + LISTINGS_PERIOD + "AND l.status <> 'DELETED'"), LINK)
                .chart("status", "Listing status breakdown", ChartType.DONUT, Unit.COUNT, "Listings",
                        sql.points(query, "SELECT l.status, COUNT(*)" + LISTINGS_PERIOD + "GROUP BY l.status ORDER BY 2 DESC"))
                .chart("mode", "Transaction mode", ChartType.BAR, Unit.COUNT, "Listings",
                        sql.points(query, "SELECT COALESCE(l.transaction_mode, 'IN_APP_PAYMENT'), COUNT(*)"
                                + LISTINGS_PERIOD + "AND l.status <> 'DELETED'"
                                + " GROUP BY COALESCE(l.transaction_mode, 'IN_APP_PAYMENT') ORDER BY 2 DESC"))
                .table("top-categories", "Categories posted",
                        List.of(Column.text("category", "Category"),
                                new Column("listings", "Listings", Unit.COUNT),
                                new Column("sold", "Sold", Unit.COUNT),
                                new Column("avg_price", "Average price", Unit.CURRENCY)),
                        sql.rows(query, "SELECT l.category AS category, COUNT(*) AS listings,"
                                + " SUM(CASE WHEN l.status = 'SOLD' THEN 1 ELSE 0 END) AS sold,"
                                + " ROUND(AVG(l.price), 2) AS avg_price"
                                + LISTINGS_PERIOD + "AND l.status <> 'DELETED'"
                                + " GROUP BY l.category ORDER BY listings DESC LIMIT 100"));
    }

    private void p2pOrders(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change total = sql.change(query, "SELECT COUNT(*)" + P2P_PERIOD);
        AnalyticsSql.Change cancelled = sql.change(query,
                "SELECT COUNT(*)" + P2P_PERIOD + "AND o.status IN ('CANCELLED', 'REFUNDED')");
        report.kpi("orders", "Peer orders placed", Unit.COUNT, total, Better.UP, LINK)
                .kpi("delivered", "Delivered or completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + P2P_PERIOD + "AND o.status IN ('DELIVERED', 'COMPLETED')"),
                        Better.UP, LINK)
                .kpi("gmv", "Net peer order value", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(o.total_amount), 0)" + P2P_PERIOD
                                + "AND o.status NOT IN ('CANCELLED', 'REFUNDED')"), Better.UP, LINK)
                .kpi("cancel-rate", "Cancelled or refunded share", Unit.PERCENT,
                        AnalyticsSql.percent(cancelled, total), Better.DOWN, LINK)
                .chart("payment-method", "Payment method", ChartType.DONUT, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT COALESCE(o.payment_method, 'UPI'), COUNT(*)" + P2P_PERIOD
                                + "GROUP BY COALESCE(o.payment_method, 'UPI') ORDER BY 2 DESC"))
                .chart("delivery-mode", "Handover mode", ChartType.BAR, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT COALESCE(o.delivery_mode, 'DOORSTEP'), COUNT(*)" + P2P_PERIOD
                                + "GROUP BY COALESCE(o.delivery_mode, 'DOORSTEP') ORDER BY 2 DESC"))
                .chart("value-trend", "Daily peer order value", ChartType.LINE, Unit.CURRENCY, "Order value",
                        sql.trend(query, "SELECT CAST(o.created_at AS DATE), COALESCE(SUM(o.total_amount), 0)"
                                + P2P_PERIOD + "AND o.status NOT IN ('CANCELLED', 'REFUNDED')"
                                + " GROUP BY CAST(o.created_at AS DATE)"));
    }

    private void commerce(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("orders", "Commerce orders", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + CO_PERIOD + "AND c.status NOT IN ('CANCELLED', 'REFUNDED')"),
                        Better.UP, COMMERCE_LINK)
                .kpi("gmv", "Commerce gross value", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(c.total_amount), 0)" + CO_PERIOD
                                + "AND c.status NOT IN ('CANCELLED', 'REFUNDED')"), Better.UP, COMMERCE_LINK)
                .kpi("escrow", "Orders currently escrowed", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + CO + "AND c.is_escrow_locked = TRUE"
                                + " AND c.status NOT IN ('COMPLETED', 'CANCELLED', 'REFUNDED')"), COMMERCE_LINK)
                .kpi("net-payout", "Vendor settlements created", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(s.net_payout), 0)" + SETTLEMENTS
                                + "AND s.created_at >= :from AND s.created_at < :to"), Better.NEITHER, VENDOR_LINK)
                .chart("by-channel", "Orders by commerce channel", ChartType.BAR, Unit.CURRENCY, "Order value",
                        sql.points(query, "SELECT c.channel, COALESCE(SUM(c.total_amount), 0)" + CO_PERIOD
                                + "AND c.status NOT IN ('CANCELLED', 'REFUNDED') GROUP BY c.channel ORDER BY 2 DESC"))
                .chart("by-status", "Commerce order status", ChartType.DONUT, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT c.status, COUNT(*)" + CO_PERIOD + "GROUP BY c.status ORDER BY 2 DESC"))
                .table("recent-settlements", "Commerce settlement summary",
                        List.of(Column.text("vendor", "Vendor"),
                                Column.text("status", "Status"),
                                new Column("orders", "Orders", Unit.COUNT),
                                new Column("gross", "Gross", Unit.CURRENCY),
                                new Column("payout", "Net payout", Unit.CURRENCY)),
                        sql.rows(query, "SELECT COALESCE(s.vendor_id, 'Seller') AS vendor, s.status AS status,"
                                + " s.total_orders_count AS orders, s.gross_amount AS gross, s.net_payout AS payout"
                                + SETTLEMENTS + "AND s.created_at >= :from AND s.created_at < :to"
                                + " ORDER BY s.gross_amount DESC LIMIT 100"));
    }
}
