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

class PropertyCrmAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new PropertyCrmAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void listingsPipelineAndBrokersRespectSocietyAndSoftDeletes() {
        listing(COMMUNITY, "RENT", "ACTIVE", new BigDecimal("35000.00"), 1400);
        listing(OTHER_COMMUNITY, "SALE", "ACTIVE", new BigDecimal("9500000.00"), 2200);

        long l1 = lead(COMMUNITY, "SITE_VISIT", "PORTAL", 120, false, "PENDING");
        lead(COMMUNITY, "NEW", "BROKER", 90, true, null);
        long l2 = lead(OTHER_COMMUNITY, "NEW", "PORTAL", 300, false, "PENDING");

        activity(l1, "CALL", "CONNECTED");
        activity(l2, "CALL", "CONNECTED");

        long b1 = broker(COMMUNITY, "Apex Realty", true);
        long b2 = broker(OTHER_COMMUNITY, "Other Realty", true);
        commission(b1, l1, "APPROVED", new BigDecimal("2.40"));
        commission(b2, l2, "APPROVED", new BigDecimal("6.00"));

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "active-listings").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "leads").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "pipeline-lakhs").value()).isEqualByComparingTo("120");
        assertThat(kpi(overview, "active-brokers").value()).isEqualByComparingTo("1");

        AnalyticsReport pipeline = report("pipeline");
        assertThat(kpi(pipeline, "activities").value()).isEqualByComparingTo("1");
        assertThat(kpi(pipeline, "connected-calls").value()).isEqualByComparingTo("1");

        AnalyticsReport brokers = report("brokers");
        assertThat(kpi(brokers, "approved-lakhs").value()).isEqualByComparingTo("2.40");
    }

    private void listing(long communityId, String kind, String status, BigDecimal price, int sqft) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.property_listing (id, community_id, owner_id, kind, title, price,"
                        + " area_sqft, status, created_at, version) VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, communityId, USER, kind, "3BHK " + id, price, sqft, status, NOW.minusHours(3), 0L);
    }

    private long lead(long communityId, String stage, String source, int budget, boolean deleted, String approval) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.cpos_crm_lead (id, community_id, lead_name, source, stage, lead_type,"
                        + " budget_lakhs, days_in_stage, days_total, is_deleted, approval_status, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, communityId, "Prospect " + id, source, stage, "APARTMENT", budget, 2, 5,
                deleted, approval, NOW.minusHours(4), NOW.minusHours(4));
        return id;
    }

    private void activity(long leadId, String type, String outcome) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.cpos_crm_activity (id, lead_id, activity_type, call_outcome, created_at)"
                        + " VALUES (?,?,?,?,?)",
                id, leadId, type, outcome, NOW.minusHours(2));
    }

    private long broker(long communityId, String name, boolean active) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.cpos_broker (id, community_id, broker_name, commission_rate, is_active, created_at)"
                        + " VALUES (?,?,?,?,?,?)",
                id, communityId, name, new BigDecimal("2.00"), active, NOW.minusDays(5));
        return id;
    }

    private void commission(long brokerId, long leadId, String status, BigDecimal lakhs) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.cpos_broker_commission (id, broker_id, lead_id, commission_rate,"
                        + " commission_lakhs, status, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?)",
                id, brokerId, leadId, new BigDecimal("2.00"), lakhs, status, NOW.minusHours(1), NOW.minusHours(1));
    }
}
