package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectsAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private int next = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new ProjectsAnalyticsProvider(sql);
    }

    @BeforeEach
    void projects() {
        ignoreForeignKeys();
        project(9301L, COMMUNITY, "IN_PROGRESS", TODAY.minusDays(3), 1000, 1200);
        project(9302L, COMMUNITY, "PLANNING", TODAY.plusDays(30), 5000, 500);
        project(9303L, OTHER_COMMUNITY, "IN_PROGRESS", TODAY.minusDays(3), 1000, 9000);
    }

    @Test
    void countsOnlyThisSocietysProjects() {
        var overview = report("overview");
        assertThat(kpi(overview, "active").value()).isEqualByComparingTo("2");
        assertThat(kpi(overview, "late").value()).isEqualByComparingTo("1");

        var spending = report("spending");
        assertThat(kpi(spending, "spent").value()).isEqualByComparingTo("1700");
        assertThat(kpi(spending, "over").value()).isEqualByComparingTo("1");
        assertThat(spending.tables().get(0).rows()).hasSize(2);

        assertThat(kpi(report("milestones"), "delayed").value()).isEqualByComparingTo("2");
    }

    @Test
    void handoverCountsOnlyThisSocietysDefects() {
        LocalDateTime now = LocalDateTime.now();
        snag(COMMUNITY, "ASSIGNED", now.minusDays(4), null, true);
        snag(COMMUNITY, "RE_INSPECTION_PASSED", now.minusDays(4), now.minusDays(2), false);
        snag(OTHER_COMMUNITY, "ASSIGNED", now.minusDays(4), null, true);

        var report = report("handover");
        assertThat(kpi(report, "logged").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "open").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "time").value()).isEqualByComparingTo("48");
        assertThat(report.attention()).extracting(a -> a.key() + a.count()).containsExactly("blocking1");
    }

    private void snag(long community, String status, LocalDateTime reported, LocalDateTime inspected, boolean blocker) {
        jdbc.update("INSERT INTO manacommunity.snag_items (community_id, project_id, flat_number, tower_name, floor_number,"
                + " snag_code, category, severity, status, reported_at, re_inspection_date, rework_count, re_inspection_count,"
                + " possession_blocker, buyer_acknowledged, created_at, updated_at)"
                + " VALUES (?, 1, '101', 'A', 1, ?, 'PLUMBING', 'MAJOR', ?, ?, ?, 0, 0, ?, FALSE, ?, ?)",
                community, "S-" + next++, status, reported, inspected, blocker, reported, reported);
    }

    private void project(long id, long community, String status, LocalDate target, int budget, int spent) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO manacommunity.cp_project (id, community_id, title, category, status, priority, target_date,"
                + " approved_budget, funding_source, created_at, updated_at)"
                + " VALUES (?, ?, 'Title', 'SECURITY', ?, 'HIGH', ?, ?, 'CORPUS', ?, ?)", id, community, status, target, budget, now, now);
        jdbc.update("INSERT INTO manacommunity.cp_project_expense (project_id, description, amount, expense_date, category,"
                + " payment_mode, created_at) VALUES (?, 'Text', ?, ?, 'LABOUR', 'UPI', ?)", id, spent, TODAY.minusDays(1), now);
        jdbc.update("INSERT INTO manacommunity.cp_project_milestone (project_id, title, due_date, progress_percent)"
                + " VALUES (?, 'Step', ?, 40)", id, TODAY.minusDays(2));
    }
}
