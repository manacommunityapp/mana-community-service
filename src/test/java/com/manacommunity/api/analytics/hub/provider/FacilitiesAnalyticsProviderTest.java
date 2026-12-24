package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class FacilitiesAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new FacilitiesAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void maintenanceCountsPlannedJobsAndDirtyAreas() {
        for (long community : new long[]{COMMUNITY, OTHER_COMMUNITY}) {
            schedule(community, "Lift service", TODAY.plusDays(3), true);
        }
        schedule(COMMUNITY, "Tank wash", TODAY.plusDays(20), true);
        schedule(COMMUNITY, "Old job", TODAY.plusDays(1), false);
        job(COMMUNITY, "Scheduled Maintenance: Lift service", "RESOLVED", NOW.minusDays(5), NOW.minusDays(4));
        job(COMMUNITY, "Scheduled Maintenance: Pump check", "OPEN", NOW.minusDays(10), null);
        job(COMMUNITY, "Broken lamp", "OPEN", NOW.minusDays(10), null);
        job(OTHER_COMMUNITY, "Scheduled Maintenance: Lift service", "OPEN", NOW.minusDays(10), null);
        dirtyArea(COMMUNITY, NOW.minusDays(2), NOW.minusDays(2).plusHours(3), false);
        dirtyArea(COMMUNITY, NOW.minusDays(1), null, true);
        dirtyArea(OTHER_COMMUNITY, NOW.minusDays(1), null, true);

        AnalyticsReport report = report("maintenance");

        assertThat(kpi(report, "schedules").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "due-soon").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "jobs-done").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "jobs-open").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "dirty-areas").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "cleaning-time").value()).isEqualByComparingTo("3");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key, AnalyticsReport.Attention::count)
                .containsExactly(tuple("jobs-waiting", 1L),
                        tuple("cleaning-escalated", 1L));
        assertThat(report.tables().get(0).rows()).extracting(row -> row.get("title"))
                .containsExactly("Lift service", "Tank wash");
    }

    @Test
    void assetsAddUpkeepCostAndCoverThatEnds() {
        asset(1L, COMMUNITY, "Lift A", "LIFT", TODAY.plusDays(10));
        asset(2L, COMMUNITY, "Pump", "PUMP", TODAY.minusDays(10));
        asset(3L, COMMUNITY, "Gate", "GATE", null);
        asset(4L, OTHER_COMMUNITY, "Lift B", "LIFT", TODAY.minusDays(10));
        upkeep(1L, "COMPLETED", TODAY.minusDays(3), "1500");
        upkeep(2L, "OVERDUE", null, null);
        upkeep(4L, "COMPLETED", TODAY.minusDays(3), "9000");

        AnalyticsReport report = report("assets");

        assertThat(kpi(report, "assets").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "upkeep-done").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "upkeep-cost").value()).isEqualByComparingTo("1500");
        assertThat(kpi(report, "upkeep-open").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key)
                .containsExactly("upkeep-overdue", "amc-expired", "amc-ending");
        assertThat(report.tables().get(0).rows()).extracting(row -> row.get("name")).containsExactly("Pump", "Lift A");
    }

    @Test
    void generatorAddsUpLoggedRunsAndRefills() {
        generator(1L, COMMUNITY, "DG 1", NOW.minusHours(1));
        generator(2L, OTHER_COMMUNITY, "DG 2", null);
        run(1L, NOW.minusDays(2), "2.5", "40", "GRID_OUTAGE");
        run(1L, NOW.minusDays(1), "0.5", "8", "SCHEDULED_TEST_RUN");
        run(1L, NOW.minusDays(40), "4", "60", "GRID_OUTAGE");
        run(2L, NOW.minusDays(1), "9", "99", "GRID_OUTAGE");
        jdbc.update("INSERT INTO manacommunity.generator_fuel_refills (generator_id, refill_date, quantity_liters,"
                + " price_per_liter, total_cost, created_at) VALUES (1, ?, 100, 90, 9000, ?)", TODAY.minusDays(1), NOW);

        AnalyticsReport report = report("generator");

        assertThat(kpi(report, "hours").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "hours").previous()).isEqualByComparingTo("4");
        assertThat(kpi(report, "outages").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "diesel").value()).isEqualByComparingTo("48");
        assertThat(kpi(report, "fuel-cost").value()).isEqualByComparingTo("9000");
        assertThat(kpi(report, "running").value()).isEqualByComparingTo("1");
        assertThat(report.tables().get(0).rows()).singleElement()
                .satisfies(row -> assertThat(row.get("generator")).isEqualTo("DG 1"));
    }

    @Test
    void waterCountsTankersTestsAndLatestTankCleaning() {
        for (long community : new long[]{COMMUNITY, OTHER_COMMUNITY}) {
            jdbc.update("INSERT INTO manacommunity.water_tanker_deliveries (status, created_at, community_id,"
                + " delivery_date, vendor_name,"
                    + " vehicle_number, capacity_liters, cost) VALUES ('RECEIVED', CURRENT_TIMESTAMP, ?, ?, 'Aqua', 'V1',"
                + " 12000, 1800)", community, NOW.minusDays(2));
            waterTest(community, "SAFE");
        }
        waterTest(COMMUNITY, "CONTAMINATED");
        tank(1L, COMMUNITY);
        tank(2L, COMMUNITY);
        tank(3L, OTHER_COMMUNITY);
        tankCleaning(1L, TODAY.minusDays(100));
        tankCleaning(1L, TODAY.plusDays(80));
        tankCleaning(2L, TODAY.minusDays(5));
        tankCleaning(3L, TODAY.minusDays(5));

        AnalyticsReport report = report("water");

        assertThat(kpi(report, "tankers").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "tanker-water").value()).isEqualByComparingTo("12000");
        assertThat(kpi(report, "tanker-cost").value()).isEqualByComparingTo("1800");
        assertThat(kpi(report, "tests").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "tests-safe").value()).isEqualByComparingTo("50");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key, AnalyticsReport.Attention::count)
                .containsExactly(tuple("contaminated", 1L),
                        tuple("cleaning-overdue", 1L));
    }

    @Test
    void stockValuesWhatIsLeftAndListsWhatRunsLow() {
        product(1L, COMMUNITY, "Bulbs", 20, 5, 10);
        product(2L, COMMUNITY, "Chlorine", 10, 8, 4);
        product(3L, COMMUNITY, "Filters", 6, 6, 2);
        product(4L, OTHER_COMMUNITY, "Bulbs", 5, 5, 2);
        stockOrder(1L, COMMUNITY, "PURCHASE", "FULFILLED", 1L, 20);
        stockOrder(2L, COMMUNITY, "SALES", "OPEN", 1L, 5);
        stockOrder(3L, OTHER_COMMUNITY, "PURCHASE", "OPEN", 4L, 70);

        AnalyticsReport report = report("stock");

        assertThat(kpi(report, "items").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "stock-value").value()).isEqualByComparingTo("1700");
        assertThat(kpi(report, "bought").value()).isEqualByComparingTo("2000");
        assertThat(kpi(report, "sold").value()).isEqualByComparingTo("500");
        assertThat(kpi(report, "orders-open").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("out-of-stock", "running-low");
        assertThat(report.tables().get(0).rows()).extracting(row -> row.get("item")).containsExactly("Filters", "Chlorine");
    }

    @Test
    void procurementCoversRequestsOrdersAndWork() {
        for (long community : new long[]{COMMUNITY, OTHER_COMMUNITY}) {
            jdbc.update("INSERT INTO manacommunity.purchase_requests (community_id, title, description, category,"
                    + " estimated_amount, status, requested_by, created_at, updated_at)"
                    + " VALUES (?, 'Mops', 'Mops', 'CLEANING', 500, 'REQUESTED', 'Asha', ?, ?)", community, NOW.minusDays(1), NOW);
            workOrder(community, "WO-1-" + community, "COMPLETED", NOW.minusDays(3), NOW.minusDays(3).plusHours(6), null);
        }
        workOrder(COMMUNITY, "WO-2", "ASSIGNED", NOW.minusDays(5), null, TODAY.minusDays(1));
        jdbc.update("INSERT INTO manacommunity.supplier_profiles (active, verification_status, id, business_name,"
                + " created_at, updated_at)"
                + " VALUES (TRUE, 'VERIFIED', 1, 'Clean Co', ?, ?)", NOW, NOW);
        purchaseOrder(COMMUNITY, "PO-1", "SENT", "1180", TODAY.minusDays(2));
        purchaseOrder(COMMUNITY, "PO-2", "CANCELLED", "700", TODAY.plusDays(2));
        purchaseOrder(OTHER_COMMUNITY, "PO-3", "SENT", "9999", TODAY.minusDays(2));

        AnalyticsReport report = report("procurement");

        assertThat(kpi(report, "requests").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "ordered").value()).isEqualByComparingTo("1180");
        assertThat(kpi(report, "work-done").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "work-open").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "work-time").value()).isEqualByComparingTo("6");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key)
                .containsExactly("requests-waiting", "delivery-late", "work-late");
    }

    private void schedule(long community, String title, LocalDate due, boolean active) {
        jdbc.update("INSERT INTO manacommunity.maintenance_schedule (created_at, updated_at, community_id, title,"
                + " category, recurrence_type,"
                + " next_due_date, is_active) VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?, ?, 'LIFT', 'MONTHLY', ?,"
                + " ?)", community, title, due, active);
    }

    private void job(long community, String title, String status, LocalDateTime created, LocalDateTime resolved) {
        jdbc.update("INSERT INTO manacommunity.helpdesk_tickets (priority, escalation_level, sla_minutes, sla_paused,"
                + " sla_elapsed_minutes, is_parent_incident, child_count, "
                + "community_id, resident_id, flat_no, title, category, status,"
                + " created_at, updated_at, resolved_at) VALUES ('MEDIUM', 0, 0, FALSE, 0, FALSE, 0, "
                + "?, 0, 'COMMON-FACILITY', ?, 'MAINTENANCE', ?, ?, ?, ?)",
                community, title, status, created, created, resolved);
    }

    private void dirtyArea(long community, LocalDateTime reported, LocalDateTime completed, boolean escalated) {
        jdbc.update("INSERT INTO manacommunity.housekeeping_tasks (community_id, location_type, status, resident_reported,"
                + " resident_reported_at, completed_at, escalated, duration_minutes, escalation_level, rating_score,"
                + " created_at, updated_at) VALUES (?, 'GYM', ?, TRUE, ?, ?, ?, 0, 0, 0, ?, ?)",
                community, completed == null ? "REPORTED_DIRTY" : "COMPLETED", reported, completed, escalated, reported, reported);
    }

    private void asset(long id, long community, String name, String category, LocalDate amcEnds) {
        jdbc.update("INSERT INTO manacommunity.community_asset (id, community_id, name, category, amc_expiry, status,"
                + " created_at, updated_at) VALUES (?, ?, ?, ?, ?, 'OPERATIONAL', ?, ?)",
                id, community, name, category, amcEnds, NOW, NOW);
    }

    private void upkeep(long asset, String status, LocalDate completed, String cost) {
        jdbc.update("INSERT INTO manacommunity.asset_maintenance_log (asset_id, task_description, status, scheduled_date,"
                + " completed_date, cost_actual, created_at) VALUES (?, 'Service', ?, ?, ?, CAST(? AS NUMERIC(12, 2)), ?)",
                asset, status, TODAY.minusDays(4), completed, cost, NOW);
    }

    private void generator(long id, long community, String name, LocalDateTime runStarted) {
        jdbc.update("INSERT INTO manacommunity.generator_assets (status, fuel_tank_capacity_liters, current_fuel_liters,"
                + " total_run_hours, last_service_hours, service_interval_hours, "
                + "id, community_id, name, make_model, serial_number,"
                + " capacity_kva, run_started_at, created_at, updated_at) VALUES ('STANDBY', 0, 0, 0, 0, 0, "
                + "?, ?, ?, 'M', ?, 100, ?, ?, ?)",
                id, community, name, "SN-" + id, runStarted, NOW, NOW);
    }

    private void run(long generator, LocalDateTime started, String hours, String litres, String reason) {
        jdbc.update("INSERT INTO manacommunity.generator_run_logs (generator_id, start_time, end_time, duration_hours,"
                + " start_fuel_liters, end_fuel_liters, diesel_consumed_liters, units_generated_kwh, reason, created_at)"
                + " VALUES (?, ?, ?, CAST(? AS NUMERIC(8, 2)), 0, 0, CAST(? AS NUMERIC(8, 2)), 10, ?, ?)",
                generator, started, started, hours, litres, reason, NOW);
    }

    private void waterTest(long community, String result) {
        jdbc.update("INSERT INTO manacommunity.water_quality_tests (created_at, community_id, test_date, source_location,"
                + " ph, tds_ppm,"
                + " hardness_ppm, status) VALUES (CURRENT_TIMESTAMP, ?, ?, 'Sump', 7.1, 300, 120, ?)",
                community, NOW.minusDays(1), result);
    }

    private void tank(long id, long community) {
        jdbc.update("INSERT INTO manacommunity.water_storage_tanks (id, community_id, name, tank_type, capacity_liters,"
                + " current_level_liters, low_level_threshold_liters, sensor_status, created_at, updated_at)"
                + " VALUES (?, ?, 'Tank', 'SUMP', 0, 0, 0, 'ONLINE', ?, ?)", id, community, NOW, NOW);
    }

    private void tankCleaning(long tank, LocalDate due) {
        jdbc.update("INSERT INTO manacommunity.tank_cleaning_schedules (tank_id, last_cleaned_date, next_due_date,"
                + " cleaning_type, status, created_at, updated_at) VALUES (?, ?, ?, 'MANUAL_SCRUB', 'COMPLETED', ?, ?)",
                tank, due.minusDays(180), due, NOW, NOW);
    }

    private void product(long id, long community, String name, int ordered, int sold, int reorderLevel) {
        jdbc.update("INSERT INTO manacommunity.retail_products (id, community_id, name, category, unit_price, reorder_level,"
                + " units_ordered, units_sold, created_at, updated_at) VALUES (?, ?, ?, 'Upkeep', 100, ?, ?, ?, ?, ?)",
                id, community, name, reorderLevel, ordered, sold, NOW, NOW);
    }

    private void stockOrder(long id, long community, String type, String status, long product, int quantity) {
        jdbc.update("INSERT INTO manacommunity.retail_orders (id, community_id, code, order_type, party_id, order_date, status,"
                + " created_at, updated_at) VALUES (?, ?, ?, ?, 1, ?, ?, ?, ?)",
                id, community, "O-" + id, type, TODAY.minusDays(1), status, NOW, NOW);
        jdbc.update("INSERT INTO manacommunity.retail_order_lines (order_id, product_id, qty, unit_price) VALUES (?, ?,"
                + " ?, 100)",
                id, product, quantity);
    }

    private void workOrder(long community, String number, String status, LocalDateTime created, LocalDateTime completed,
                           LocalDate planned) {
        jdbc.update("INSERT INTO manacommunity.vms_work_orders (priority, community_id, work_order_number, title, type, status,"
                + " scheduled_date, completed_at, created_at, updated_at) VALUES ('MEDIUM', ?, ?, 'Fix', 'REPAIR', ?, ?,"
                + " ?, ?, ?)",
                community, number, status, planned, completed, created, created);
    }

    private void purchaseOrder(long community, String number, String status, String total, LocalDate delivery) {
        jdbc.update("INSERT INTO manacommunity.procurement_purchase_orders (delivery_charge, community_id, po_number,"
                + " supplier_id, status,"
                + " sub_total, gst_amount, grand_total, delivery_deadline, delivery_address, created_at, updated_at)"
                + " VALUES (0, ?, ?, 1, ?, 0, 0, CAST(? AS NUMERIC(12, 2)), ?, 'Gate 1', ?, ?)",
                community, number, status, total, delivery, NOW.minusDays(4), NOW);
    }
}
