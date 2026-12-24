package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class HealthAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new HealthAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void enforcesSmallCellSuppressionAndSocietyIsolation() {
        for (int i = 0; i < 5; i++) {
            appointment(COMMUNITY, "VIDEO", "CONFIRMED");
        }
        for (int i = 0; i < 3; i++) {
            appointment(COMMUNITY, "IN_PERSON", "CONFIRMED");
        }
        appointment(COMMUNITY, "VIDEO", "CANCELLED");
        appointment(OTHER_COMMUNITY, "VIDEO", "CONFIRMED");

        labCollection(COMMUNITY, "BOOKED");
        medicineOrder(COMMUNITY, "DELIVERED");
        wellnessAppt(COMMUNITY, "ONLINE", "CONFIRMED", new BigDecimal("800.00"));
        diagnosticsSla(COMMUNITY, true, true, false);
        diagnosticsSla(OTHER_COMMUNITY, true, false, true);
        policy(COMMUNITY, "HEALTH", "ACTIVE_VERIFIED", new BigDecimal("500000.00"));
        policy(OTHER_COMMUNITY, "HEALTH", "ACTIVE_VERIFIED", new BigDecimal("900000.00"));

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "appointments").value()).isEqualByComparingTo("8");
        assertThat(kpi(overview, "lab-collections").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "medicine-orders").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "wellness").value()).isEqualByComparingTo("1");
        assertThat(overview.charts().get(1).points()).extracting(AnalyticsReport.Point::label)
                .containsExactly("Video");

        AnalyticsReport ops = report("care-ops");
        assertThat(kpi(ops, "sla-rate").value()).isEqualByComparingTo("0.0");

        AnalyticsReport insurance = report("insurance");
        assertThat(kpi(insurance, "active").value()).isEqualByComparingTo("1");
        assertThat(kpi(insurance, "sum-insured").value()).isEqualByComparingTo("500000.00");
        assertThat(insurance.charts().get(0).points()).isEmpty();
    }

    private void appointment(long tenantId, String mode, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.health_appointment (id, tenant_id, appointment_uuid, doctor_id,"
                        + " patient_id, booked_by_user_id, slot_date, slot_start_time, slot_end_time, mode, status,"
                        + " consultation_fee, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, tenantId, UUID.randomUUID(), 1L, UUID.randomUUID(), USER, TODAY,
                "10:00:00", "10:30:00", mode, status, new BigDecimal("500.00"), NOW.minusHours(3), NOW.minusHours(3));
    }

    private void labCollection(long tenantId, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.health_lab_home_collection (id, tenant_id, booking_uuid,"
                        + " resident_user_id, patient_id, status, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?)",
                id, tenantId, UUID.randomUUID(), USER, UUID.randomUUID(), status, NOW.minusHours(2), NOW.minusHours(2));
    }

    private void medicineOrder(long tenantId, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.health_medicine_order (id, tenant_id, order_uuid, resident_user_id,"
                        + " total, status, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?)",
                id, tenantId, UUID.randomUUID(), USER, new BigDecimal("350.00"), status, NOW.minusHours(2), NOW.minusHours(2));
    }

    private void wellnessAppt(long tenantId, String mode, String status, BigDecimal fee) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.wellness_appointment (id, provider_id, user_id, community_id,"
                        + " appt_date, time_slot, session_mode, fee, status, booking_ref, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, 1L, USER, tenantId, TODAY, "09:00", mode, fee, status, "WL-" + id, NOW.minusHours(2));
    }

    private void diagnosticsSla(long communityId, boolean breach, boolean escalated, boolean deliveredOnTime) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.diagnostics_sla (id, community_id, partner_id, partner_name,"
                        + " test_category, sla_hours, report_due_at, report_delivered_at, order_id, patient_user_id,"
                        + " breach, breach_notified, escalated, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, communityId, 1L, "Lab Co", "Blood Panel", 24, Instant.now().plusSeconds(3600),
                deliveredOnTime ? Instant.now() : null, id, USER, breach, false, escalated, Instant.now());
    }

    private void policy(long communityId, String category, String status, BigDecimal sumInsured) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.insurance_policy (id, user_id, community_id, insurer_name,"
                        + " product_name, category, data_source, sum_insured, status, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, USER, communityId, "Insurer", "Health Plus", category, "PARTNER_VERIFIED",
                sumInsured, status, NOW.minusHours(2), NOW.minusHours(2));
    }
}
