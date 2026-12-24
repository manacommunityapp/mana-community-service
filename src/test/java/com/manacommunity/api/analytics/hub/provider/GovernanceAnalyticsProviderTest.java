package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class GovernanceAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private int next = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new GovernanceAnalyticsProvider(sql);
    }

    @BeforeEach
    void records() {
        ignoreForeignKeys();
        LocalDateTime now = LocalDateTime.now();
        noc(COMMUNITY, "PENDING", now.minusDays(10), null);
        noc(COMMUNITY, "APPROVED", now.minusDays(4), now.minusDays(2));
        noc(OTHER_COMMUNITY, "PENDING", now.minusDays(10), null);
        resolution(9201L, COMMUNITY, 5);
        resolution(9202L, COMMUNITY, 4);
        resolution(9203L, OTHER_COMMUNITY, 6);
    }

    @Test
    void nocCountsOnlyThisSocietysRequests() {
        var report = report("noc");

        assertThat(kpi(report, "raised").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "decided").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "pending").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "time").value()).isEqualByComparingTo("48");
        assertThat(report.attention()).hasSize(1);
    }

    @Test
    void turnoutIsCountedAndSmallResultsAreHidden() {
        assertThat(kpi(report("voting"), "votes").value()).isEqualByComparingTo("9");
        var results = report("resolutions").tables().get(0).rows();
        assertThat(results).hasSize(2);
        assertThat(results).filteredOn(row -> row.get("approval") == null).hasSize(1);
        assertThat(kpi(report("resolutions"), "passed").value()).isEqualByComparingTo("2");
    }

    private void noc(long community, String status, LocalDateTime raised, LocalDateTime decided) {
        jdbc.update("INSERT INTO manacommunity.noc_requests (community_id, resident_id, noc_type, description, status,"
                + " created_at, decided_at) VALUES (?, 1, 'RENOVATION', 'Text', ?, ?, ?)", community, status, raised, decided);
    }

    private void resolution(long id, long community, int votes) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO manacommunity.governance_resolution (id, resolution_number, title, passed_on, status,"
                + " community_id, voting_status, required_quorum_pct, resolution_type, threshold_pct, approval_pct,"
                + " finalized_at, created_at) VALUES (?, ?, 'Title', ?, 'PASSED', ?, 'PASSED', 25, 'ORDINARY', 50, 80, ?, ?)",
                id, "R-" + id, LocalDate.now(), community, now.minusHours(1), now.minusDays(2));
        for (int i = 0; i < votes; i++) {
            int voter = next++;
            jdbc.update("INSERT INTO manacommunity.governance_resolution_vote (resolution_id, community_id, flat_id,"
                    + " voter_user_id, vote_choice, weight_applied, receipt_hash, cast_at) VALUES (?, ?, ?, ?, 'FOR', 1, ?, ?)",
                    id, community, voter, voter, "h" + voter, now.minusHours(2));
        }
    }
}
