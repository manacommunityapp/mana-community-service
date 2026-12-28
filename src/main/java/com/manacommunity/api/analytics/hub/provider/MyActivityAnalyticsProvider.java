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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Personal resident activity analytics across bookings, events, marketplace orders, and helpdesk tickets.
 * Strictly scoped to {@code :userId}.
 */
@Component
@RequiredArgsConstructor
public class MyActivityAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "my-activity", "My bookings, events & orders", "Personal",
            "Your amenity bookings, community event sign-ups, marketplace orders and support tickets",
            AnalyticsModule.Scope.PERSONAL,
            List.of(),
            List.of(),
            List.of(
                    new Page("overview", "Overview", "Personal activity across bookings, events, orders and helpdesk")));

    private static final String BOOKINGS = " FROM manacommunity.resource_booking b WHERE b.booked_by = :userId AND b.created_at >= :from AND b.created_at < :to ";
    private static final String EVENTS = " FROM manacommunity.event_booking_registrations r WHERE r.user_id = :userId AND r.created_at >= :from AND r.created_at < :to ";
    private static final String ORDERS = " FROM manacommunity.marketplace_orders o WHERE o.buyer_id = :userId AND o.created_at >= :from AND o.created_at < :to ";
    private static final String TICKETS = " FROM manacommunity.helpdesk_ticket t WHERE t.raised_by = :userId AND t.created_at >= :from AND t.created_at < :to ";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        if (!"overview".equals(page)) throw new IllegalArgumentException(page);
        report.kpi("bookings", "Amenity bookings", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + BOOKINGS), Better.UP, "/bookings")
                .kpi("events", "Event registrations", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + EVENTS), Better.UP, "/events")
                .kpi("orders", "Marketplace orders", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ORDERS), Better.UP, "/marketplace/orders")
                .kpi("tickets", "Helpdesk tickets raised", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + TICKETS), Better.DOWN, "/helpdesk")
                .chart("activity-trend", "Bookings and event sign-ups over time", ChartType.LINE, Unit.COUNT,
                        List.of("Bookings", "Events"),
                        sql.trend(query,
                                "SELECT CAST(b.created_at AS DATE), COUNT(*)" + BOOKINGS + "GROUP BY CAST(b.created_at AS DATE)",
                                "SELECT CAST(r.created_at AS DATE), COUNT(*)" + EVENTS + "GROUP BY CAST(r.created_at AS DATE)"))
                .note("Shows only records created under your own Mana account.");
    }
}
