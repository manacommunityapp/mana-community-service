package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class JobsAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new JobsAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void postingsAndApplicationsExcludeOtherSociety() {
        long j1 = job(COMMUNITY, "Backend Engineer", "Acme", "FULL_TIME", "ACTIVE", true);
        long j2 = job(COMMUNITY, "Facility Lead", "Society", "PART_TIME", "FILLED", false);
        long j3 = job(OTHER_COMMUNITY, "Other Role", "Other", "FULL_TIME", "ACTIVE", true);

        application(j1, "PENDING");
        application(j1, "SHORTLISTED");
        application(j2, "PENDING");
        application(j3, "PENDING");

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "active").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "posted").value()).isEqualByComparingTo("2");
        assertThat(kpi(overview, "applications").value()).isEqualByComparingTo("3");
        assertThat(kpi(overview, "filled").value()).isEqualByComparingTo("1");

        AnalyticsReport postings = report("postings");
        assertThat(kpi(postings, "referrals").value()).isEqualByComparingTo("1");
        assertThat(kpi(postings, "referral-share").value()).isEqualByComparingTo("50.0");

        AnalyticsReport apps = report("applications");
        assertThat(kpi(apps, "pending").value()).isEqualByComparingTo("2");
        assertThat(kpi(apps, "referral-apps").value()).isEqualByComparingTo("2");
    }

    private long job(long communityId, String title, String company, String jobType, String status, boolean referral) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.job (id, title, company, job_type, is_referral, status,"
                        + " posted_by, community_id, created_at) VALUES (?,?,?,?,?,?,?,?,?)",
                id, title, company, jobType, referral, status, USER, communityId, NOW.minusHours(4));
        return id;
    }

    private void application(long jobId, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.job_application (id, job_id, applicant_id, applied_at, status)"
                        + " VALUES (?,?,?,?,?)",
                id, jobId, USER + id, NOW.minusHours(2), status);
    }
}
