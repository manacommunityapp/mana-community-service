package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class FreshFoodAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new FreshFoodAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void freshFoodAndSubscriptionsIsolateSociety() {
        long f1 = freshOrder(COMMUNITY, "DELIVERED", new BigDecimal("650.00"), "Morning");
        freshOrder(COMMUNITY, "CANCELLED", new BigDecimal("300.00"), "Evening");
        freshOrder(OTHER_COMMUNITY, "DELIVERED", new BigDecimal("1900.00"), "Morning");

        fulfilmentGroup(f1, "MANA_DELIVERY", "VEGETARIAN", true, new BigDecimal("650.00"));

        freshSub(COMMUNITY, "ACTIVE", new BigDecimal("120.00"));
        freshSub(COMMUNITY, "PAUSED", new BigDecimal("90.00"));
        freshSub(OTHER_COMMUNITY, "ACTIVE", new BigDecimal("500.00"));

        dailyBasket(COMMUNITY, true, false, "DAILY");
        dailyBasket(COMMUNITY, true, true, "WEEKDAYS");
        dailyBasket(OTHER_COMMUNITY, true, false, "DAILY");

        foodOrder(COMMUNITY, "HOME_CHEF", "DELIVERY", "DELIVERED", new BigDecimal("420.00"), true);
        foodOrder(COMMUNITY, "RESTAURANT", "TAKEAWAY", "CANCELLED", new BigDecimal("800.00"), false);
        foodOrder(OTHER_COMMUNITY, "RESTAURANT", "DELIVERY", "DELIVERED", new BigDecimal("950.00"), false);

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "fresh-orders").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "food-orders").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "active-baskets").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "active-subs").value()).isEqualByComparingTo("1");

        AnalyticsReport fresh = report("fresh-orders");
        assertThat(kpi(fresh, "orders").value()).isEqualByComparingTo("2");
        assertThat(kpi(fresh, "gmv").value()).isEqualByComparingTo("650.00");
        assertThat(kpi(fresh, "cold-chain").value()).isEqualByComparingTo("1");

        AnalyticsReport subs = report("subscriptions");
        assertThat(kpi(subs, "daily-value").value()).isEqualByComparingTo("120.00");
        assertThat(kpi(subs, "baskets-paused").value()).isEqualByComparingTo("1");

        AnalyticsReport food = report("food");
        assertThat(kpi(food, "gmv").value()).isEqualByComparingTo("420.00");
        assertThat(kpi(food, "group-orders").value()).isEqualByComparingTo("1");
    }

    private long freshOrder(long communityId, String status, BigDecimal amount, String slot) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.fresh_order (id, community_id, resident_id, status, total_amount,"
                        + " delivery_slot, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?)",
                id, communityId, USER, status, amount, slot, NOW.minusHours(3), NOW.minusHours(3));
        return id;
    }

    private void fulfilmentGroup(long orderId, String mode, String dietary, boolean coldChain, BigDecimal subtotal) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.fresh_fulfilment_group (id, group_reference, order_id, group_number,"
                        + " fulfilment_owner_type, delivery_mode, status, subtotal_amount, total_weight_g,"
                        + " requires_cold_chain, dietary_category, failed_otp_attempts, is_handover_locked, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, "FG-" + id, orderId, 1, "VENDOR", mode, "PACKED", subtotal, new BigDecimal("500.00"),
                coldChain, dietary, 0, false, NOW.minusHours(2), NOW.minusHours(2));
    }

    private void freshSub(long communityId, String status, BigDecimal dailyAmount) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.fresh_subscription (id, community_id, resident_id, status, start_date,"
                        + " delivery_days_mask, daily_total_amount, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?)",
                id, communityId, USER + id, status, TODAY.minusDays(5), 127, dailyAmount, Instant.now(), Instant.now());
    }

    private void dailyBasket(long communityId, boolean active, boolean paused, String frequency) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.daily_basket (id, user_id, community_id, is_active, is_paused,"
                        + " paused_credit_days, frequency, delivery_slot, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, USER + id, communityId, active, paused, 0, frequency, "7AM-8AM", NOW.minusDays(2), NOW.minusDays(2));
    }

    private void foodOrder(long communityId, String providerType, String orderType, String status,
                           BigDecimal total, boolean group) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.food_orders (id, order_number, user_id, provider_type, order_type,"
                        + " status, total_amount, is_group_order, community_id, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, "FO-" + id, USER, providerType, orderType, status, total, group, communityId,
                NOW.minusHours(2), NOW.minusHours(2));
    }
}
