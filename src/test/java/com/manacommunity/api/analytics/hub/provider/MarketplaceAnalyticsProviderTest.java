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

class MarketplaceAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new MarketplaceAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void overviewKeepsP2pAndCommerceSeparatePerSociety() {
        listing(COMMUNITY, "Cycle", "Sports", "ACTIVE", new BigDecimal("4500.00"));
        listing(OTHER_COMMUNITY, "Sofa", "Furniture", "ACTIVE", new BigDecimal("9500.00"));

        p2pOrder(COMMUNITY, "COMPLETED", new BigDecimal("4500.00"));
        p2pOrder(COMMUNITY, "CANCELLED", new BigDecimal("1200.00"));
        p2pOrder(OTHER_COMMUNITY, "COMPLETED", new BigDecimal("8800.00"));

        commerceOrder(COMMUNITY, "GROUP_BUY", "CONFIRMED", new BigDecimal("1500.00"), true);
        commerceOrder(COMMUNITY, "GROUP_BUY", "CANCELLED", new BigDecimal("900.00"), false);
        commerceOrder(OTHER_COMMUNITY, "GROUP_BUY", "CONFIRMED", new BigDecimal("6000.00"), true);

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "active-listings").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "p2p-orders").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "p2p-volume").value()).isEqualByComparingTo("4500.00");
        assertThat(kpi(overview, "commerce-orders").value()).isEqualByComparingTo("1");

        AnalyticsReport commerce = report("commerce");
        assertThat(kpi(commerce, "gmv").value()).isEqualByComparingTo("1500.00");
        assertThat(kpi(commerce, "escrow").value()).isEqualByComparingTo("1");
    }

    @Test
    void listingsAndSettlementsExcludeOtherSociety() {
        listing(COMMUNITY, "Table", "Furniture", "SOLD", new BigDecimal("3000.00"));
        listing(COMMUNITY, "Deleted", "Other", "DELETED", new BigDecimal("100.00"));
        listing(OTHER_COMMUNITY, "Desk", "Furniture", "SOLD", new BigDecimal("7000.00"));

        settlement(COMMUNITY, "vendor-1", 10, new BigDecimal("5000.00"), new BigDecimal("4750.00"), "PENDING");
        settlement(OTHER_COMMUNITY, "vendor-2", 5, new BigDecimal("9000.00"), new BigDecimal("8500.00"), "PENDING");

        AnalyticsReport listings = report("listings");
        assertThat(kpi(listings, "posted").value()).isEqualByComparingTo("1");
        assertThat(kpi(listings, "sold").value()).isEqualByComparingTo("1");

        AnalyticsReport commerce = report("commerce");
        assertThat(kpi(commerce, "net-payout").value()).isEqualByComparingTo("4750.00");
    }

    private void listing(long communityId, String title, String category, String status, BigDecimal price) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.marketplace_listings (id, title, price, category, status,"
                        + " seller_id, community_id, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?)",
                id, title, price, category, status, USER, communityId, NOW.minusHours(4), NOW.minusHours(4));
    }

    private void p2pOrder(long communityId, String status, BigDecimal total) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.marketplace_orders (id, order_number, buyer_id, seller_id,"
                        + " community_id, status, subtotal_amount, total_amount, payment_method, payment_status,"
                        + " delivery_mode, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, "P2P-" + id, USER, USER + 1, communityId, status, total, total,
                "UPI", "PAID", "DOORSTEP", NOW.minusHours(3), NOW.minusHours(3));
    }

    private void commerceOrder(long communityId, String channel, String status, BigDecimal total, boolean escrow) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.commerce_order (id, order_number, channel, buyer_id, community_id,"
                        + " status, subtotal_amount, total_amount, is_escrow_locked, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, "CO-" + id, channel, USER, communityId, status, total, total, escrow, NOW.minusHours(2), NOW.minusHours(2));
    }

    private void settlement(long communityId, String vendorId, int count, BigDecimal gross, BigDecimal net, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.commerce_settlement (id, settlement_number, vendor_id, community_id,"
                        + " cycle_start_date, cycle_end_date, total_orders_count, gross_amount, platform_fee,"
                        + " deductions, net_payout, status, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, "CS-" + id, vendorId, communityId, Instant.now().minusSeconds(86400), Instant.now(),
                count, gross, gross.subtract(net), BigDecimal.ZERO, net, status, NOW.minusHours(1), NOW.minusHours(1));
    }
}
