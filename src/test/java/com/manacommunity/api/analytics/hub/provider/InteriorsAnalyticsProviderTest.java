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

class InteriorsAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new InteriorsAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void quotesMilestonesAndProvidersFilterThroughCommunityRequest() {
        long sp1 = serviceProvider(COMMUNITY, "Studio A", "VERIFIED");
        serviceProvider(OTHER_COMMUNITY, "Studio B", "VERIFIED");

        long sr1 = serviceRequest(COMMUNITY, sp1, "IN_PROGRESS");
        long sr2 = serviceRequest(OTHER_COMMUNITY, sp1 + 10, "IN_PROGRESS");

        quote(sr1, sp1, "ACCEPTED", new BigDecimal("250000.00"), false);
        quote(sr1, sp1, "SUBMITTED", new BigDecimal("180000.00"), true);
        quote(sr2, sp1 + 10, "ACCEPTED", new BigDecimal("900000.00"), false);

        milestone(sr1, sp1, "RELEASED", new BigDecimal("50000.00"), true, true);
        milestone(sr1, sp1, "SCHEDULED", new BigDecimal("100000.00"), false, false);
        milestone(sr2, sp1 + 10, "RELEASED", new BigDecimal("400000.00"), true, true);

        changeRequest(sr1, "PENDING");
        siteVisit(sr1, sp1, true);
        siteVisit(sr2, sp1 + 10, true);

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "submitted").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "in-progress").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "quotes").value()).isEqualByComparingTo("2");
        assertThat(kpi(overview, "verified-providers").value()).isEqualByComparingTo("1");

        AnalyticsReport quotes = report("quotes");
        assertThat(kpi(quotes, "accepted").value()).isEqualByComparingTo("1");
        assertThat(kpi(quotes, "accept-rate").value()).isEqualByComparingTo("50.0");
        assertThat(kpi(quotes, "revisions").value()).isEqualByComparingTo("1");

        AnalyticsReport milestones = report("milestones");
        assertThat(kpi(milestones, "released").value()).isEqualByComparingTo("50000.00");
        assertThat(kpi(milestones, "scheduled").value()).isEqualByComparingTo("100000.00");
        assertThat(kpi(milestones, "change-requests").value()).isEqualByComparingTo("1");

        AnalyticsReport providers = report("providers");
        assertThat(kpi(providers, "visits-completed").value()).isEqualByComparingTo("1");
    }

    private long serviceProvider(long communityId, String name, String verification) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.service_provider (id, user_id, community_id, provider_type,"
                        + " business_name, verification_status, total_jobs_completed, avg_rating, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?)",
                id, USER + id, communityId, "COMPANY", name, verification, 4, new BigDecimal("4.80"), NOW.minusDays(5));
        return id;
    }

    private long serviceRequest(long communityId, long providerId, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.service_request (id, requester_id, community_id, category_id, title,"
                        + " urgency, status, assigned_provider_id, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, USER, communityId, 1L, "Modular Kitchen", "NORMAL", status, providerId, NOW.minusDays(2), NOW.minusDays(2));
        return id;
    }

    private void quote(long reqId, long providerId, String status, BigDecimal amount, boolean revision) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.sp_service_quote (id, service_request_id, provider_id, quoted_amount,"
                        + " material_allowance, labor_amount, tax_amount, status, version_number, revision_requested, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, reqId, providerId, amount, new BigDecimal("100000.00"), new BigDecimal("120000.00"),
                new BigDecimal("30000.00"), status, 1, revision, NOW.minusHours(5));
    }

    private void milestone(long reqId, long providerId, String status, BigDecimal amount,
                           boolean authorized, boolean released) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.interior_payment_milestone (id, service_request_id, provider_id, title,"
                        + " amount, status, authorized_at, released_at, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, reqId, providerId, "Design Phase", amount, status,
                authorized ? NOW.minusHours(3) : null, released ? NOW.minusHours(1) : null, NOW.minusDays(1), NOW.minusDays(1));
    }

    private void changeRequest(long reqId, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.interior_change_request (id, service_request_id, proposed_by,"
                        + " description, price_delta, status, created_at) VALUES (?,?,?,?,?,?,?)",
                id, reqId, USER, "Add wardrobe", new BigDecimal("25000.00"), status, NOW.minusHours(2));
    }

    private void siteVisit(long reqId, long providerId, boolean completed) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.interior_site_visit (id, service_request_id, provider_id, requested_by,"
                        + " scheduled_date, status, completed_at, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?)",
                id, reqId, providerId, USER, TODAY, completed ? "COMPLETED" : "REQUESTED",
                completed ? NOW.minusHours(2) : null, NOW.minusDays(1), NOW.minusDays(1));
    }
}
