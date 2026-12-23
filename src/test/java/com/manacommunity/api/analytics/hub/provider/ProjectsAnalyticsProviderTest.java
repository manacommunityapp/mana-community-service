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
