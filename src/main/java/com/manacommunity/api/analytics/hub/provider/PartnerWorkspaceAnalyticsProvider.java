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
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Role-safe partner & workspace analytics for Vendors, Service Providers, Healthcare Providers, Sports Coaches, and HR Managers.
 * Every query is scoped strictly to {@code :userId}'s own listings/orders or active workspace community.
 */
@Component
@RequiredArgsConstructor
public class PartnerWorkspaceAnalyticsProvider implements AnalyticsProvider {

    private static final Set<String> ALLOWED_ROLES = Set.of(
            "SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "SOCIETY_ADMIN",
            "VENDOR", "VENDOR_OWNER", "VENDOR_MANAGER", "VENDOR_ACCOUNTANT",
            "SERVICE_PROVIDER", "TECHNICIAN", "DOCTOR", "HEALTH_PROVIDER",
            "COACH", "SPORTS_ADMIN", "HR_ADMIN", "HR_MANAGER"
    );

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "partner-workspace", "Partner & store analytics", "Workspace",
            "Your seller orders, active listings, fulfillment velocity and ratings",
            AnalyticsModule.Scope.WORKSPACE,
            List.of(),
            List.of(),
            List.of(
                    new Page("sales", "Orders & fulfillment", "Orders received, delivered and pending for your listings"),
                    new Page("catalog", "Listings & demand", "Active catalog items and daily order activity")));

    private static final String SELLER_ORDERS =
            " FROM manacommunity.marketplace_orders o WHERE o.seller_id = :userId AND o.created_at >= :from AND o.created_at < :to ";
    private static final String SELLER_LISTINGS =
            " FROM manacommunity.marketplace_listings l WHERE l.seller_id = :userId ";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public boolean canAccess(UserPrincipal principal, AppUser user) {
        if (user == null || user.getId() == null) return false;
        return ALLOWED_ROLES.stream().anyMatch(user::hasRole);
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "sales" -> sales(query, report);
            case "catalog" -> catalog(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void sales(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("orders", "Orders received", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + SELLER_ORDERS), Better.UP, "/orders")
                .kpi("delivered", "Orders completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + SELLER_ORDERS + "AND UPPER(o.status) IN ('DELIVERED','COMPLETED')"),
                        Better.UP, "/orders")
                .kpi("cancelled", "Orders cancelled", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + SELLER_ORDERS + "AND UPPER(o.status) = 'CANCELLED'"),
                        Better.DOWN, "/orders")
                .chart("orders-trend", "Daily orders received", ChartType.LINE, Unit.COUNT, "Orders",
                        sql.trend(query, "SELECT CAST(o.created_at AS DATE), COUNT(*)" + SELLER_ORDERS
                                + "GROUP BY CAST(o.created_at AS DATE)"))
                .note("Operational metrics are scoped to your seller/provider account; settlement payouts remain restricted to finance roles.");
    }

    private void catalog(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("listings", "Total listings", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + SELLER_LISTINGS), "/products")
                .kpi("active-listings", "Active listings", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + SELLER_LISTINGS + "AND UPPER(l.status) = 'ACTIVE'"), "/products")
                .chart("by-status", "Orders by status", ChartType.DONUT, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT o.status, COUNT(*)" + SELLER_ORDERS + "GROUP BY o.status ORDER BY 2 DESC"));
    }
}
