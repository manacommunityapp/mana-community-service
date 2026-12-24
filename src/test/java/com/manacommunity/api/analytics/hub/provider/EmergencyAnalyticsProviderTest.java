package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static com.manacommunity.api.analytics.hub.provider.TestRows.insert;
import static org.assertj.core.api.Assertions.assertThat;

class EmergencyAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new EmergencyAnalyticsProvider(sql);
    }

    @BeforeEach
    void records() {
        ignoreForeignKeys();
        LocalDateTime start = NOW.minusDays(2);
        sos(COMMUNITY, "FIRE", "RESOLVED", start, start.plusMinutes(1), start.plusMinutes(2), start.plusMinutes(20));
        sos(COMMUNITY, "FIRE", "FALSE_ALARM", start, start.plusMinutes(3), start.plusMinutes(10), start.plusMinutes(40));
        sos(COMMUNITY, "LIFT_STUCK", "TRIGGERED", start, null, null, null);
        sos(OTHER_COMMUNITY, "FIRE", "TRIGGERED", start, null, null, null);

        evacuation(1L, COMMUNITY);
        evacuation(2L, OTHER_COMMUNITY);
        person(1L, COMMUNITY, start.plusMinutes(6));
        person(1L, COMMUNITY, null);
        person(2L, OTHER_COMMUNITY, null);
        order(COMMUNITY);
        order(OTHER_COMMUNITY);

        guardSos(COMMUNITY, "ACKNOWLEDGED", start.plusMinutes(5));
        guardSos(COMMUNITY, "ACTIVE", null);
        guardSos(OTHER_COMMUNITY, "ACTIVE", null);
    }

    @Test
    void alertsOfThisSocietyOnly() {
        AnalyticsReport report = report("alerts");

        assertThat(kpi(report, "raised").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "closed").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "false-alarms").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "open").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L);
    }

    @Test
    void responseTimes() {
        AnalyticsReport report = report("response");

        assertThat(kpi(report, "acknowledge").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "arrive").value()).isEqualByComparingTo("6");
        assertThat(kpi(report, "close").value()).isEqualByComparingTo("30");
        assertThat(kpi(report, "in-time").value()).isEqualByComparingTo("50");
        assertThat(report.charts().get(0).points()).extracting(AnalyticsReport.Point::label)
                .containsExactly("1–3 minutes", "3–10 minutes", "Not acknowledged");
        assertThat(report.tables().get(0).rows()).hasSize(2);
    }

    @Test
    void evacuationsShowNoNames() {
        AnalyticsReport report = report("evacuations");

        assertThat(kpi(report, "evacuations").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "people").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "safe").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "safe-time").value()).isEqualByComparingTo("6");
        assertThat(report.charts().get(1).points()).singleElement()
                .satisfies(point -> assertThat(point.values().get(0)).isEqualByComparingTo("1"));
        assertThat(report.tables().get(0).rows()).singleElement()
                .satisfies(row -> assertThat(row).doesNotContainValue("Person"));
    }

    @Test
    void guardAlerts() {
        AnalyticsReport report = report("guard-alerts");

        assertThat(kpi(report, "raised").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "answered").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "answer-time").value()).isEqualByComparingTo("5");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L);
    }

    private void sos(long community, String type, String status, LocalDateTime raised, LocalDateTime acknowledged,
                     LocalDateTime arrived, LocalDateTime resolved) {
        insert(jdbc, "sos_incident", "community_id", community, "resident_id", 1L, "emergency_type", type, "severity", "CRITICAL",
                "status", status, "lockdown_initiated", false, "sla_target_seconds", 180, "siren_override", false, "ingest_channel", "WEB",
                "triggered_at", raised, "acknowledged_at", acknowledged, "arrived_at", arrived, "resolved_at", resolved);
    }

    private void evacuation(long id, long community) {
        insert(jdbc, "evacuation_broadcasts", "id", id, "community_id", community, "tower_block", "A", "emergency_type", "GAS_LEAK",
                "severity", "CRITICAL", "message", "Text", "residents_count", 2, "staff_count", 0, "visitors_count", 0,
                "sms_fallback_count", 0, "created_at", NOW.minusDays(2));
    }

    private void person(long broadcast, long community, LocalDateTime safe) {
        insert(jdbc, "evacuation_muster_roster", "broadcast_id", broadcast, "community_id", community, "tower_block", "A",
                "person_category", "RESIDENT", "person_name", "Person", "status", safe == null ? "ALERTED" : "SAFE_AT_ASSEMBLY",
                "marked_safe_at", safe);
    }

    private void order(long community) {
        insert(jdbc, "gate_lockdown_log", "community_id", community, "lockdown_directive", "EVACUATION_OPEN_ALL", "created_at",
                NOW.minusDays(2));
    }

    private void guardSos(long community, String status, LocalDateTime acknowledged) {
        insert(jdbc, "guard_sos", "community_id", community, "guard_user_id", 1L, "status", status, "created_at", NOW.minusDays(2),
                "acknowledged_at", acknowledged);
    }
}
