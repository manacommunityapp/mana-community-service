package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static com.manacommunity.api.analytics.hub.provider.TestRows.insert;
import static org.assertj.core.api.Assertions.assertThat;

class GuardsAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new GuardsAnalyticsProvider(sql);
    }

    @BeforeEach
    void records() {
        ignoreForeignKeys();
        guard(1L, COMMUNITY);
        guard(2L, OTHER_COMMUNITY);
        LocalDate day = TODAY.minusDays(3);
        // On time, for 8 hours.
        shift(COMMUNITY, 1L, day, LocalTime.of(6, 0), LocalTime.of(14, 0), "COMPLETED", day.atTime(6, 10), day.atTime(14, 10));
        // Half an hour late, through the night, for 8 hours.
        shift(COMMUNITY, 1L, day, LocalTime.of(22, 0), LocalTime.of(6, 0), "COMPLETED", day.atTime(22, 30), day.plusDays(1).atTime(6, 30));
        shift(COMMUNITY, 1L, day.plusDays(1), LocalTime.of(6, 0), LocalTime.of(14, 0), "SCHEDULED", null, null);
        shift(COMMUNITY, 1L, day.plusDays(1), LocalTime.of(14, 0), LocalTime.of(20, 0), "CANCELLED", null, null);
        shift(COMMUNITY, 1L, TODAY.plusDays(2), LocalTime.of(6, 0), LocalTime.of(14, 0), "SCHEDULED", null, null);
        shift(OTHER_COMMUNITY, 2L, day, LocalTime.of(6, 0), LocalTime.of(14, 0), "MISSED", null, null);

        round(1L, COMMUNITY, "COMPLETED", NOW.minusDays(1), NOW.minusDays(1).plusMinutes(40));
        round(2L, COMMUNITY, "IN_PROGRESS", NOW.minusDays(1), null);
        round(3L, OTHER_COMMUNITY, "IN_PROGRESS", NOW.minusDays(1), null);
        stop(1L, "Tower A", "COMPLETED");
        stop(1L, "Tower B", "SKIPPED");
        stop(3L, "Tower A", "SKIPPED");
        scan(COMMUNITY);
        scan(OTHER_COMMUNITY);

        handover(1L, COMMUNITY, TODAY.minusDays(2), "ACKNOWLEDGED");
        handover(2L, COMMUNITY, TODAY.minusDays(1), "PENDING");
        handover(3L, OTHER_COMMUNITY, TODAY.minusDays(1), "PENDING");
        insert(jdbc, "guard_handover_item", "handover_id", 1L, "category", "KEYS", "description", "Text", "priority", "HIGH");
        insert(jdbc, "guard_handover_item", "handover_id", 3L, "category", "KEYS", "description", "Text", "priority", "HIGH");
        diary(COMMUNITY);
        diary(OTHER_COMMUNITY);

        incident(COMMUNITY, "THEFT", "RESOLVED", NOW.minusDays(4), NOW.minusDays(3));
        incident(COMMUNITY, "NOISE", "OPEN", NOW.minusDays(5), null);
        incident(OTHER_COMMUNITY, "THEFT", "OPEN", NOW.minusDays(5), null);
    }

    @Test
    void shiftCover() {
        AnalyticsReport report = report("cover");

        assertThat(kpi(report, "planned").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "cover").value()).isEqualByComparingTo("66.7");
        assertThat(kpi(report, "missed").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "late").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "guards").value()).isEqualByComparingTo("1");
        assertThat(report.tables().get(0).rows()).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("guard", "Guard 1");
            assertThat(((Number) row.get("hours")).doubleValue()).isEqualTo(8.0);
        });
    }

    @Test
    void aShiftRunningNowWithNobodyCheckedInNeedsAttention() {
        LocalDateTime start = NOW.minusHours(1).withNano(0);
        LocalDateTime end = NOW.plusHours(1).withNano(0);
        shift(COMMUNITY, 1L, start.toLocalDate(), start.toLocalTime(), end.toLocalTime(), "SCHEDULED", null, null);

        AnalyticsReport report = report("cover");

        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("uncovered");
        assertThat(kpi(report, "missed").value()).isEqualByComparingTo("1");
    }

    @Test
    void patrolRounds() {
        AnalyticsReport report = report("patrols");

        assertThat(kpi(report, "rounds").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "completed").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "duration").value()).isEqualByComparingTo("40");
        assertThat(kpi(report, "scans").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "skipped").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L);
        assertThat(report.tables().get(0).rows()).hasSize(2);
    }

    @Test
    void handovers() {
        AnalyticsReport report = report("handovers");

        assertThat(kpi(report, "written").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "accepted").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "items").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "diary").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L);
    }

    @Test
    void incidents() {
        AnalyticsReport report = report("incidents");

        assertThat(kpi(report, "reported").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "closed").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "open").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "close-time").value()).isEqualByComparingTo("24");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L);
        assertThat(report.tables().get(0).rows()).hasSize(2);
    }

    private void guard(long id, long community) {
        insert(jdbc, "guard_profile", "id", id, "community_id", community, "full_name", "Guard " + id, "status", "ACTIVE");
    }

    private void shift(long community, long guard, LocalDate date, LocalTime start, LocalTime end, String status,
                       LocalDateTime in, LocalDateTime out) {
        insert(jdbc, "guard_shift", "community_id", community, "guard_id", guard, "shift_date", date, "start_time", start,
                "end_time", end, "gate", "Main", "status", status, "check_in_time", in, "check_out_time", out);
    }

    private void round(long id, long community, String status, LocalDateTime start, LocalDateTime end) {
        insert(jdbc, "patrol_round", "id", id, "community_id", community, "guard_id", 1L, "route_name", "Main", "start_time", start,
                "end_time", end, "status", status);
    }

    private void stop(long round, String checkpoint, String status) {
        insert(jdbc, "patrol_round_stop", "round_id", round, "checkpoint_name", checkpoint, "status", status, "logged_at", NOW.minusDays(1));
    }

    private void scan(long community) {
        insert(jdbc, "patrol_log", "guard_id", 1L, "checkpoint_id", 1L, "scanned_at", NOW.minusDays(1), "community_id", community,
                "created_at", NOW.minusDays(1));
    }

    private void handover(long id, long community, LocalDate date, String status) {
        insert(jdbc, "guard_shift_handover", "id", id, "community_id", community, "shift_date", date, "shift_type", "MORNING",
                "status", status, "created_at", NOW);
    }

    private void diary(long community) {
        insert(jdbc, "guard_daily_log", "community_id", community, "guard_user_id", 1L, "log_date", TODAY.minusDays(1), "entry", "Text",
                "category", "GENERAL", "shift_type", "MORNING", "created_at", NOW.minusDays(1));
    }

    private void incident(long community, String type, String status, LocalDateTime reported, LocalDateTime resolved) {
        insert(jdbc, "security_incident", "community_id", community, "type", type, "title", "Title", "status", status, "priority", "HIGH",
                "location", "Main gate", "created_at", reported, "resolved_at", resolved);
    }
}
