package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class GroupBuyingAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new GroupBuyingAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void overviewDealsAndOrdersExcludeCancelledAndOtherSociety() {
        long d1 = deal(COMMUNITY, "Olive Oil Bulk", "Grocery", "OPEN", 25, 20, 15);
        long d2 = deal(OTHER_COMMUNITY, "Other Oil", "Grocery", "OPEN", 50, 20, 30);

        order(COMMUNITY, d1, "CONFIRMED", new BigDecimal("2000.00"), new BigDecimal("400.00"),
                new BigDecimal("50.00"), BigDecimal.ZERO);
        order(COMMUNITY, d1, "CANCELLED", new BigDecimal("1000.00"), new BigDecimal("200.00"),
                BigDecimal.ZERO, new BigDecimal("1000.00"));
        order(OTHER_COMMUNITY, d2, "CONFIRMED", new BigDecimal("9000.00"), new BigDecimal("1500.00"),
                BigDecimal.ZERO, BigDecimal.ZERO);

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "open-deals").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "orders").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "gross").value()).isEqualByComparingTo("2000.00");
        assertThat(kpi(overview, "savings").value()).isEqualByComparingTo("450.00");

        AnalyticsReport deals = report("deals");
        assertThat(kpi(deals, "reached").value()).isEqualByComparingTo("1");
        assertThat(kpi(deals, "participants").value()).isEqualByComparingTo("15");

        AnalyticsReport orders = report("orders");
        assertThat(kpi(orders, "cancelled").value()).isEqualByComparingTo("1");
        assertThat(kpi(orders, "refunds").value()).isEqualByComparingTo("1050.00");
    }

    @Test
    void settlementsAddReservesAndPayoutsForOwnSocietyOnly() {
        long d1 = deal(COMMUNITY, "Honey", "Pantry", "COMPLETED", 30, 30, 20);
        settlement(COMMUNITY, d1, "Honey", "FarmCo", new BigDecimal("10000.00"),
                new BigDecimal("500.00"), new BigDecimal("200.00"), new BigDecimal("9300.00"), "SETTLED");
        settlement(OTHER_COMMUNITY, d1 + 10, "Honey", "OtherCo", new BigDecimal("50000.00"),
                new BigDecimal("2500.00"), new BigDecimal("1000.00"), new BigDecimal("46500.00"), "SETTLED");

        AnalyticsReport settlements = report("settlements");
        assertThat(kpi(settlements, "count").value()).isEqualByComparingTo("1");
        assertThat(kpi(settlements, "gross").value()).isEqualByComparingTo("10000.00");
        assertThat(kpi(settlements, "commission").value()).isEqualByComparingTo("500.00");
        assertThat(kpi(settlements, "reserve").value()).isEqualByComparingTo("200.00");
        assertThat(kpi(settlements, "net-payout").value()).isEqualByComparingTo("9300.00");
    }

    private long deal(long communityId, String title, String category, String status,
                      int committed, int target, int participants) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.group_buy_deal (id, community_id, title, category, vendor_name,"
                        + " pricing_model, pricing_type, mrp, standard_price, current_price, committed_qty, target_qty,"
                        + " current_participants, deal_status, deal_ends_at, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, communityId, title, category, "Vendor " + id, "THRESHOLD", "QUANTITY",
                new BigDecimal("500.00"), new BigDecimal("450.00"), new BigDecimal("400.00"),
                committed, target, participants, status, NOW.plusDays(3), NOW.minusHours(5), NOW.minusHours(5));
        return id;
    }

    private void order(long communityId, long dealId, String status, BigDecimal total,
                       BigDecimal savings, BigDecimal tierRefund, BigDecimal refund) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.group_buy_order (id, order_number, community_id, user_id, deal_id,"
                        + " deal_title, quantity, unit_price, total_amount, savings_amount, status, payment_method,"
                        + " tier_price_refund_amount, refund_amount, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, "GB-" + id, communityId, USER, dealId, "Deal " + dealId, 2, new BigDecimal("400.00"),
                total, savings, status, "UPI", tierRefund, refund, NOW.minusHours(3), NOW.minusHours(3));
    }

    private void settlement(long communityId, long dealId, String title, String vendor, BigDecimal gross,
                            BigDecimal commission, BigDecimal reserve, BigDecimal net, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.group_buy_settlement (id, deal_id, deal_title, community_id, vendor_id,"
                        + " vendor_name, total_orders, total_quantity, gross_sales_amount, platform_commission_rate,"
                        + " platform_commission_amount, community_reserve_rate, community_reserve_amount,"
                        + " tier_refunds_total, net_vendor_payout, settlement_status, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, dealId, title, communityId, "V-" + id, vendor, 10, 20, gross,
                new BigDecimal("5.00"), commission, new BigDecimal("2.00"), reserve,
                BigDecimal.ZERO, net, status, NOW.minusHours(2), NOW.minusHours(2));
    }
}
