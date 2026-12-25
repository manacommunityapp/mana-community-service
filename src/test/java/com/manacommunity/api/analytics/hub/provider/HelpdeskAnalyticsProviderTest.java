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

class HelpdeskAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private int next;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new HelpdeskAnalyticsProvider(sql);
    }

    @BeforeEach
    void tickets() {
        ignoreForeignKeys();
        LocalDateTime now = LocalDateTime.now();
        ticket(COMMUNITY, "PLUMBING", "RESOLVED", now.minusDays(3), now.minusDays(2), now.minusDays(1), 4);
        ticket(COMMUNITY, "PLUMBING", "RESOLVED", now.minusDays(5), now.minusDays(2), now.minusDays(4), 2);
        ticket(COMMUNITY, "ELECTRICAL", "OPEN", now.minusDays(6), null, now.minusDays(5), null);
        ticket(COMMUNITY, "ELECTRICAL", "OPEN", now.minusDays(40), null, null, null);
        ticket(OTHER_COMMUNITY, "PLUMBING", "OPEN", now.minusDays(1), null, now.minusHours(1), null);
    }

    @Test
    void overviewCountsOnlyThisSocietysTickets() {
        AnalyticsReport report = report("overview");

        assertThat(kpi(report, "raised").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "raised").previous()).isEqualByComparingTo("1");
        assertThat(kpi(report, "resolved").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "unresolved").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "resolution-time").value()).isEqualByComparingTo("48");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).contains("overdue");
        assertThat(report.charts().get(0).points()).hasSize(30);
        assertThat(report.charts().get(0).points().stream().map(p -> p.values().get(0))
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("3");
    }

    @Test
    void deadlinesAndRatings() {
        assertThat(kpi(report("deadlines"), "on-time").value()).isEqualByComparingTo("50");
        assertThat(report("deadlines").tables().get(0).rows()).hasSize(1);
        assertThat(kpi(report("satisfaction"), "rating").value()).isEqualByComparingTo("3");
        assertThat(report("categories").tables().get(0).rows()).hasSize(2);
    }

    private void ticket(long community, String category, String status, LocalDateTime raised, LocalDateTime resolved,
                        LocalDateTime due, Integer rating) {
        jdbc.update("""
                INSERT INTO manacommunity.helpdesk_ticket (ticket_number, subject, description, category, priority,
                    status, raised_by, community_id, created_at, updated_at, resolved_at, sla_due_at, satisfaction_rating,
                    is_escalated, escalation_level, resident_signoff, urgency_score, sla_status, reopen_count)
                VALUES (?, 'Subject', 'Text', ?, 'HIGH', ?, 1, ?, ?, ?, ?, ?, ?, FALSE, 0, FALSE, 0, 'ON_TRACK', 0)""",
                "AT-" + next++, category, status, community, raised, raised, resolved, due, rating);
    }
}
