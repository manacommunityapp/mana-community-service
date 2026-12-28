package com.manacommunity.api.analytics.hub;

import com.manacommunity.api.support.BaseRepositoryTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks every analytics provider must pass; extend it once per module. It runs each page's SQL against the
 * real table definitions, over a short and a long period. Add tests of the figures, with records of two
 * societies (or two people), to the subclass.
 */
public abstract class AnalyticsProviderTestBase extends BaseRepositoryTest {

    protected static final long COMMUNITY = 9001L;
    protected static final long OTHER_COMMUNITY = 9002L;
    protected static final long USER = 9101L;
    protected static final LocalDate TODAY = LocalDate.now();
    // Anchored at TODAY noon so tests run across 00:00 IST never insert timestamps >= :to (TODAY + 1).
    protected static final LocalDateTime TODAY_NOON = TODAY.atTime(12, 0);
    protected static final Instant TODAY_NOON_INSTANT = TODAY_NOON.atZone(ZoneId.systemDefault()).toInstant();

    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;

    protected AnalyticsProvider provider;

    protected abstract AnalyticsProvider provider(AnalyticsSql sql);

    @BeforeEach
    void createProvider() {
        provider = provider(new AnalyticsSql(dataSource));
    }

    /** Lets a test insert only the columns it cares about, without the rows they refer to. */
    protected void ignoreForeignKeys() {
        jdbc.execute("SET REFERENTIAL_INTEGRITY FALSE");
    }

    protected AnalyticsReport report(String page) {
        return report(page, new AnalyticsQuery(COMMUNITY, USER, TODAY.minusDays(29), TODAY));
    }

    protected AnalyticsReport report(String page, AnalyticsQuery query) {
        AnalyticsReport.Builder builder = new AnalyticsReport.Builder();
        provider.build(page, query, builder);
        return builder.build(provider.module().key(), page, query);
    }

    protected static AnalyticsReport.Kpi kpi(AnalyticsReport report, String key) {
        return report.kpis().stream().filter(kpi -> kpi.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void moduleIsDescribedCompletely() {
        AnalyticsModule module = provider.module();
        assertThat(module.key()).matches("[a-z][a-z0-9-]*");
        assertThat(module.label()).isNotBlank();
        assertThat(module.group()).isNotBlank();
        assertThat(module.pages()).isNotEmpty().doesNotHaveDuplicates()
                .allSatisfy(page -> assertThat(page.key()).matches("[a-z][a-z0-9-]*"));
        if (module.scope() == AnalyticsModule.Scope.COMMUNITY) {
            assertThat(module.permissions()).as("who may open a society's figures").isNotEmpty();
        }
    }

    @Test
    void everyPageLoadsWithoutRecords() {
        for (AnalyticsModule.Page page : provider.module().pages()) {
            for (int days : new int[]{1, 30, 365}) {
                check(page.key(), report(page.key(),
                        new AnalyticsQuery(COMMUNITY, USER, TODAY.minusDays(days - 1L), TODAY)));
            }
        }
    }

    private static void check(String page, AnalyticsReport report) {
        assertThat(report.kpis().size() + report.charts().size() + report.tables().size())
                .as("content of %s", page).isPositive();
        Set<String> keys = new HashSet<>();
        report.kpis().forEach(kpi -> {
            assertThat(keys.add("kpi " + kpi.key())).as("one kpi %s on %s", kpi.key(), page).isTrue();
            assertThat(kpi.link() == null || kpi.link().startsWith("/")).as("link of %s", kpi.key()).isTrue();
        });
        report.charts().forEach(chart -> {
            assertThat(keys.add("chart " + chart.key())).as("one chart %s on %s", chart.key(), page).isTrue();
            assertThat(chart.points()).as("values in %s", chart.key())
                    .allSatisfy(point -> assertThat(point.values()).hasSameSizeAs(chart.series()));
        });
        report.tables().forEach(table -> {
            assertThat(keys.add("table " + table.key())).as("one table %s on %s", table.key(), page).isTrue();
            table.rows().forEach(row -> table.columns().forEach(column ->
                    assertThat(row).as("row of %s", table.key()).containsKey(column.key())));
        });
    }
}
