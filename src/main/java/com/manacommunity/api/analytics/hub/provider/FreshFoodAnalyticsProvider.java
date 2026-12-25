package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsModule;
import com.manacommunity.api.analytics.hub.AnalyticsModule.Page;
import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Better;
import com.manacommunity.api.analytics.hub.AnalyticsReport.ChartType;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Column;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Unit;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.constants.PermissionConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Mana Fresh groceries, recurring daily baskets and community food orders.
 * Fresh orders ({@code fresh_order}) and food kitchen/restaurant orders ({@code food_orders}) are shown separately.
 * Unpopulated {@code food_restaurant_analytics}, {@code fresh_order_refund}, {@code fresh_picklist_item},
 * and {@code fresh_substitution_rule} tables are omitted.
 */
@Component
@RequiredArgsConstructor
public class FreshFoodAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "fresh-food", "Fresh and food", "Commerce",
            "Mana Fresh orders, fulfilment dispatches, recurring baskets and food orders",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_FOOD_OS),
            List.of(
                    PermissionConstants.VIEW_FOOD_ANALYTICS,
                    PermissionConstants.MANAGE_FOOD_ORDERS,
                    PermissionConstants.MANAGE_FOOD_SUBSCRIPTIONS),
            List.of(
                    new Page("overview", "Overview", "Fresh and food order volume and active subscriptions"),
                    new Page("fresh-orders", "Fresh orders and dispatch", "Mana Fresh orders, slots and fulfilment groups"),
                    new Page("subscriptions", "Baskets and subscriptions", "Recurring Fresh plans and daily baskets"),
                    new Page("food", "Food and dining orders", "Kitchen, home-chef and dining order volume")));

    private static final String FRESH = " FROM manacommunity.fresh_order o WHERE o.community_id = :communityId ";
    private static final String FRESH_PERIOD = FRESH + "AND o.created_at >= :from AND o.created_at < :to ";
    private static final String FULFIL = " FROM manacommunity.fresh_fulfilment_group g"
            + " JOIN manacommunity.fresh_order o ON o.id = g.order_id WHERE o.community_id = :communityId ";
    private static final String SUBS = " FROM manacommunity.fresh_subscription s WHERE s.community_id = :communityId ";
    private static final String BASKETS = " FROM manacommunity.daily_basket b WHERE b.community_id = :communityId ";
    private static final String FOOD = " FROM manacommunity.food_orders f WHERE f.community_id = :communityId ";
    private static final String FOOD_PERIOD = FOOD + "AND f.created_at >= :from AND f.created_at < :to ";

    private static final String FRESH_LINK = "/fresh";
    private static final String FOOD_LINK = "/food";
    private static final String DISPATCH_LINK = "/vendor-admin/fresh/dispatch";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "fresh-orders" -> freshOrders(query, report);
            case "subscriptions" -> subscriptions(query, report);
            case "food" -> food(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("fresh-orders", "Mana Fresh orders", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + FRESH_PERIOD + "AND o.status <> 'CANCELLED'"),
                        Better.UP, FRESH_LINK)
                .kpi("food-orders", "Food and dining orders", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + FOOD_PERIOD
                                + "AND f.status NOT IN ('CANCELLED', 'REFUNDED')"), Better.UP, FOOD_LINK)
                .kpi("active-baskets", "Active daily baskets", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + BASKETS
                                + "AND b.is_active = TRUE AND b.is_paused = FALSE"), FRESH_LINK)
                .kpi("active-subs", "Active Fresh subscriptions", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + SUBS + "AND s.status = 'ACTIVE'"), FRESH_LINK)
                .chart("trend", "Fresh and food orders", ChartType.LINE, Unit.COUNT,
                        List.of("Fresh orders", "Food orders"),
                        sql.trend(query,
                                "SELECT CAST(o.created_at AS DATE), COUNT(*)" + FRESH_PERIOD
                                        + "AND o.status <> 'CANCELLED' GROUP BY CAST(o.created_at AS DATE)",
                                "SELECT CAST(f.created_at AS DATE), COUNT(*)" + FOOD_PERIOD
                                        + "AND f.status NOT IN ('CANCELLED', 'REFUNDED') GROUP BY CAST(f.created_at AS DATE)"))
                .chart("fresh-status", "Fresh order status", ChartType.DONUT, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT o.status, COUNT(*)" + FRESH_PERIOD + "GROUP BY o.status ORDER BY 2 DESC"))
                .note("Fresh orders and food kitchen orders are tracked separately. Legacy restaurant analytics summary tables are omitted as they are not populated.");
    }

    private void freshOrders(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change all = sql.change(query, "SELECT COUNT(*)" + FRESH_PERIOD);
        AnalyticsSql.Change delivered = sql.change(query,
                "SELECT COUNT(*)" + FRESH_PERIOD + "AND o.status IN ('DELIVERED', 'PARTIAL_DELIVERED')");
        report.kpi("orders", "Fresh orders placed", Unit.COUNT, all, Better.UP, FRESH_LINK)
                .kpi("gmv", "Fresh gross order value", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(o.total_amount), 0)" + FRESH_PERIOD
                                + "AND o.status <> 'CANCELLED'"), Better.UP, FRESH_LINK)
                .kpi("delivered", "Delivered", Unit.COUNT, delivered, Better.UP, DISPATCH_LINK)
                .kpi("cold-chain", "Cold-chain fulfilment batches", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + FULFIL
                                + "AND g.requires_cold_chain = TRUE AND g.created_at >= :from AND g.created_at < :to"),
                        Better.NEITHER, DISPATCH_LINK)
                .chart("slots", "Orders by delivery slot", ChartType.BAR, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT COALESCE(o.delivery_slot, 'Standard'), COUNT(*)" + FRESH_PERIOD
                                + "AND o.status <> 'CANCELLED' GROUP BY COALESCE(o.delivery_slot, 'Standard') ORDER BY 2 DESC"))
                .chart("fulfilment-mode", "Dispatch by delivery mode", ChartType.DONUT, Unit.COUNT, "Groups",
                        sql.points(query, "SELECT g.delivery_mode, COUNT(*)" + FULFIL
                                + "AND g.created_at >= :from AND g.created_at < :to GROUP BY g.delivery_mode ORDER BY 2 DESC"))
                .table("fulfilment-dietary", "Fulfilment batches by dietary type",
                        List.of(Column.text("dietary", "Dietary category"),
                                new Column("batches", "Batches", Unit.COUNT),
                                new Column("subtotal", "Subtotal", Unit.CURRENCY)),
                        sql.rows(query, "SELECT g.dietary_category AS dietary, COUNT(*) AS batches,"
                                + " COALESCE(SUM(g.subtotal_amount), 0) AS subtotal"
                                + FULFIL + "AND g.created_at >= :from AND g.created_at < :to"
                                + " GROUP BY g.dietary_category ORDER BY batches DESC LIMIT 100"));
    }

    private void subscriptions(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("fresh-active", "Active Fresh subscriptions", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + SUBS + "AND s.status = 'ACTIVE'"), FRESH_LINK)
                .kpi("fresh-paused", "Paused Fresh subscriptions", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + SUBS + "AND s.status = 'PAUSED'"), FRESH_LINK)
                .kpi("daily-value", "Scheduled daily subscription value", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(COALESCE(s.daily_total_amount, 0)), 0)" + SUBS
                                + "AND s.status = 'ACTIVE'"), FRESH_LINK)
                .kpi("baskets-active", "Active daily baskets", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + BASKETS
                                + "AND b.is_active = TRUE AND b.is_paused = FALSE"), FRESH_LINK)
                .kpi("baskets-paused", "Paused daily baskets", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + BASKETS
                                + "AND b.is_active = TRUE AND b.is_paused = TRUE"), FRESH_LINK)
                .chart("sub-status", "Fresh subscription status", ChartType.DONUT, Unit.COUNT, "Subscriptions",
                        sql.points(query, "SELECT s.status, COUNT(*)" + SUBS + "GROUP BY s.status ORDER BY 2 DESC"))
                .chart("basket-freq", "Active baskets by frequency", ChartType.BAR, Unit.COUNT, "Baskets",
                        sql.points(query, "SELECT b.frequency, COUNT(*)" + BASKETS
                                + "AND b.is_active = TRUE GROUP BY b.frequency ORDER BY 2 DESC"));
    }

    private void food(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("orders", "Food orders placed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + FOOD_PERIOD
                                + "AND f.status NOT IN ('CANCELLED', 'REFUNDED')"), Better.UP, FOOD_LINK)
                .kpi("gmv", "Food gross order value", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(f.total_amount, 0)), 0)" + FOOD_PERIOD
                                + "AND f.status NOT IN ('CANCELLED', 'REFUNDED')"), Better.UP, FOOD_LINK)
                .kpi("delivered", "Delivered", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + FOOD_PERIOD + "AND f.status = 'DELIVERED'"),
                        Better.UP, FOOD_LINK)
                .kpi("group-orders", "Group orders", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + FOOD_PERIOD
                                + "AND f.is_group_order = TRUE AND f.status NOT IN ('CANCELLED', 'REFUNDED')"),
                        Better.UP, FOOD_LINK)
                .chart("provider-type", "Orders by kitchen type", ChartType.BAR, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT COALESCE(f.provider_type, 'RESTAURANT'), COUNT(*)" + FOOD_PERIOD
                                + "AND f.status NOT IN ('CANCELLED', 'REFUNDED')"
                                + " GROUP BY COALESCE(f.provider_type, 'RESTAURANT') ORDER BY 2 DESC"))
                .chart("order-type", "Order fulfilment type", ChartType.DONUT, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT COALESCE(f.order_type, 'DELIVERY'), COUNT(*)" + FOOD_PERIOD
                                + "AND f.status NOT IN ('CANCELLED', 'REFUNDED')"
                                + " GROUP BY COALESCE(f.order_type, 'DELIVERY') ORDER BY 2 DESC"));
    }
}
