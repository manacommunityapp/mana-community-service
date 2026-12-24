package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsModule;
import com.manacommunity.api.analytics.hub.AnalyticsModule.Page;
import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Better;
import com.manacommunity.api.analytics.hub.AnalyticsReport.ChartType;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Column;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Severity;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Unit;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.constants.PermissionConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** Upkeep of the society: planned maintenance, equipment, generator, water, stock, purchases and work orders. */
@Component
@RequiredArgsConstructor
public class FacilitiesAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "facilities", "Facilities", "Operations", "Upkeep, equipment, generator, water, stock and purchases",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_MAINTENANCE, ModuleConstants.MODULE_COMMUNITY_MGMT),
            List.of(PermissionConstants.MANAGE_MAINTENANCE, PermissionConstants.MANAGE_PROCUREMENT,
                    PermissionConstants.VIEW_ADMIN),
            List.of(
                    new Page("maintenance", "Maintenance", "Planned jobs and areas residents reported as dirty"),
                    new Page("assets", "Equipment", "What the society owns, its upkeep and its cover"),
                    new Page("generator", "Generator", "Running hours, diesel and servicing"),
                    new Page("water", "Water", "Tankers, water tests, pumps and tank cleaning"),
                    new Page("stock", "Stock", "Items in hand, items running low and orders"),
                    new Page("procurement", "Purchases and work orders", "Requests, purchase orders, work orders and contracts")));

    private static final String SCHEDULES =
            " FROM manacommunity.maintenance_schedule s WHERE s.community_id = :communityId AND s.is_active = TRUE ";
    /** Jobs the daily scheduler raises for each schedule that falls due. */
    private static final String JOBS = " FROM manacommunity.helpdesk_tickets j WHERE j.community_id = :communityId"
            + " AND j.flat_no = 'COMMON-FACILITY' AND j.title LIKE 'Scheduled Maintenance:%' ";
    private static final String JOBS_RAISED = JOBS + "AND j.created_at >= :from AND j.created_at < :to ";
    private static final String JOBS_DONE = JOBS + "AND j.resolved_at >= :from AND j.resolved_at < :to ";
    private static final String JOBS_OPEN = JOBS + "AND j.status IN ('OPEN', 'IN_PROGRESS') ";
    private static final String DIRTY_AREAS = " FROM manacommunity.housekeeping_tasks h"
            + " WHERE h.community_id = :communityId AND h.resident_reported = TRUE ";
    private static final String DIRTY_REPORTED =
            DIRTY_AREAS + "AND h.resident_reported_at >= :from AND h.resident_reported_at < :to ";

    private static final String ASSETS = " FROM manacommunity.community_asset a WHERE a.community_id = :communityId ";
    private static final String UPKEEP = " FROM manacommunity.asset_maintenance_log l"
            + " JOIN manacommunity.community_asset a ON a.id = l.asset_id WHERE a.community_id = :communityId ";
    private static final String UPKEEP_DONE = UPKEEP
            + "AND l.status = 'COMPLETED' AND l.completed_date >= :from AND l.completed_date < :to ";

    private static final String OF_GENERATOR =
            " JOIN manacommunity.generator_assets g ON g.id = r.generator_id WHERE g.community_id = :communityId ";
    private static final String RUNS = " FROM manacommunity.generator_run_logs r" + OF_GENERATOR
            + "AND r.start_time >= :from AND r.start_time < :to ";
    private static final String REFILLS = " FROM manacommunity.generator_fuel_refills r" + OF_GENERATOR
            + "AND r.refill_date >= :from AND r.refill_date < :to ";
    private static final String SERVICES = " FROM manacommunity.generator_service_records r" + OF_GENERATOR
            + "AND r.service_date >= :from AND r.service_date < :to ";

    private static final String TANKERS = " FROM manacommunity.water_tanker_deliveries d"
            + " WHERE d.community_id = :communityId AND d.delivery_date >= :from AND d.delivery_date < :to ";
    private static final String WATER_TESTS = " FROM manacommunity.water_quality_tests q"
            + " WHERE q.community_id = :communityId AND q.test_date >= :from AND q.test_date < :to ";
    private static final String PUMP_RUNS = " FROM manacommunity.water_pump_run_logs p"
            + " JOIN manacommunity.water_pumps w ON w.id = p.pump_id WHERE w.community_id = :communityId"
            + " AND p.start_time >= :from AND p.start_time < :to ";
    /** The latest cleaning recorded for each tank; earlier ones have been replaced by it. */
    private static final String TANK_CLEANING = " FROM manacommunity.tank_cleaning_schedules c"
            + " JOIN manacommunity.water_storage_tanks k ON k.id = c.tank_id WHERE k.community_id = :communityId"
            + " AND NOT EXISTS (SELECT 1 FROM manacommunity.tank_cleaning_schedules n"
            + " WHERE n.tank_id = c.tank_id AND n.next_due_date > c.next_due_date) ";

    private static final String PRODUCTS =
            " FROM manacommunity.retail_products i WHERE i.community_id = :communityId ";
    private static final String IN_HAND = "(i.units_ordered - i.units_sold)";
    private static final String LOW = "AND " + IN_HAND + " > 0 AND " + IN_HAND + " <= i.reorder_level ";
    private static final String OUT = "AND " + IN_HAND + " <= 0 ";
    private static final String STOCK_ORDERS = " FROM manacommunity.retail_orders o"
            + " JOIN manacommunity.retail_order_lines ol ON ol.order_id = o.id WHERE o.community_id = :communityId"
            + " AND o.order_date >= :from AND o.order_date < :to ";
    private static final String BOUGHT = STOCK_ORDERS + "AND o.order_type = 'PURCHASE' ";
    private static final String SOLD = STOCK_ORDERS + "AND o.order_type = 'SALES' ";

    private static final String REQUESTS =
            " FROM manacommunity.purchase_requests pr WHERE pr.community_id = :communityId ";
    private static final String REQUESTS_RAISED = REQUESTS + "AND pr.created_at >= :from AND pr.created_at < :to ";
    private static final String PURCHASE_ORDERS = " FROM manacommunity.procurement_purchase_orders po"
            + " JOIN manacommunity.supplier_profiles sp ON sp.id = po.supplier_id"
            + " WHERE po.community_id = :communityId AND po.status <> 'CANCELLED' ";
    private static final String ORDERS_PLACED = PURCHASE_ORDERS + "AND po.created_at >= :from AND po.created_at < :to ";
    private static final String WORK = " FROM manacommunity.vms_work_orders w WHERE w.community_id = :communityId ";
    private static final String WORK_RAISED = WORK + "AND w.created_at >= :from AND w.created_at < :to ";
    private static final String WORK_DONE =
            WORK + "AND w.status = 'COMPLETED' AND w.completed_at >= :from AND w.completed_at < :to ";
    private static final String WORK_OPEN =
            WORK + "AND w.status IN ('CREATED', 'ASSIGNED', 'ACCEPTED', 'IN_PROGRESS', 'ON_HOLD') ";
    private static final String CONTRACTS = " FROM manacommunity.vms_contracts c"
            + " JOIN manacommunity.vms_vendors v ON v.id = c.vendor_id"
            + " WHERE c.community_id = :communityId AND c.status = 'ACTIVE' ";

    private static final String SCHEDULES_LINK = "/maintenance/schedules";
    private static final String CLEANING_LINK = "/asset/audit";
    private static final String ASSETS_LINK = "/ops/assets";
    private static final String GENERATOR_LINK = "/maintenance/generator";
    private static final String WATER_LINK = "/maintenance/water";
    private static final String STOCK_LINK = "/community/inventory-management";
    private static final String REQUESTS_LINK = "/community/procurement";
    private static final String ORDERS_LINK = "/vendor/procurement";
    private static final String WORK_LINK = "/vendor-admin/work-orders";
    private static final String CONTRACTS_LINK = "/vendor-admin/contracts";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "maintenance" -> maintenance(query, report);
            case "assets" -> assets(query, report);
            case "generator" -> generator(query, report);
            case "water" -> water(query, report);
            case "stock" -> stock(query, report);
            case "procurement" -> procurement(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void maintenance(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String cleaned = DIRTY_AREAS + "AND h.completed_at >= :from AND h.completed_at < :to ";
        report.kpi("schedules", "Active schedules", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + SCHEDULES), SCHEDULES_LINK)
                .kpi("due-soon", "Due in the next 7 days", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + SCHEDULES + within("s.next_due_date", 7)), SCHEDULES_LINK)
                .kpi("jobs-done", "Planned jobs completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + JOBS_DONE), Better.UP, SCHEDULES_LINK)
                .kpi("jobs-open", "Planned jobs open now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + JOBS_OPEN), SCHEDULES_LINK)
                .kpi("dirty-areas", "Areas reported as dirty", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + DIRTY_REPORTED), Better.DOWN, CLEANING_LINK)
                .kpi("cleaning-time", "Average time to clean a reported area", Unit.HOURS,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (h.completed_at - h.resident_reported_at)) / 3600.0)"
                                + cleaned), Better.DOWN, null)
                .attention("jobs-waiting", "Planned jobs open for more than 7 days",
                        sql.number(query, "SELECT COUNT(*)" + JOBS_OPEN
                                + "AND j.created_at < LOCALTIMESTAMP - INTERVAL '7' DAY"), Severity.WARNING, SCHEDULES_LINK)
                .attention("cleaning-escalated", "Escalated reports of dirty areas not yet cleaned",
                        sql.number(query, "SELECT COUNT(*)" + DIRTY_AREAS
                                + "AND h.escalated = TRUE AND h.completed_at IS NULL"), Severity.CRITICAL, CLEANING_LINK)
                .chart("jobs", "Planned jobs raised and completed", ChartType.LINE, Unit.COUNT, List.of("Raised", "Completed"),
                        sql.trend(query, byDay("j.created_at", "COUNT(*)", JOBS_RAISED),
                                byDay("j.resolved_at", "COUNT(*)", JOBS_DONE)))
                .chart("schedule-categories", "Active schedules by category", ChartType.BAR, Unit.COUNT, "Schedules",
                        sql.points(query, "SELECT s.category, COUNT(*)" + SCHEDULES + "GROUP BY s.category ORDER BY 2 DESC"))
                .chart("dirty-places", "Areas reported as dirty by place", ChartType.BAR, Unit.COUNT, "Reports",
                        sql.points(query, "SELECT h.location_type, COUNT(*)" + DIRTY_REPORTED
                                + "GROUP BY h.location_type ORDER BY 2 DESC"))
                .table("upcoming", "Next planned maintenance",
                        List.of(Column.text("title", "Job"), Column.text("category", "Category"),
                                Column.text("repeats", "Repeats"), Column.text("due", "Due")),
                        sql.rows(query, "SELECT s.title AS title, s.category AS category, s.recurrence_type AS repeats,"
                                + " s.next_due_date AS due" + SCHEDULES + "ORDER BY s.next_due_date LIMIT 50"));
    }

    private void assets(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("assets", "Equipment on the register", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + ASSETS), ASSETS_LINK)
                .kpi("upkeep-done", "Upkeep jobs completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + UPKEEP_DONE), Better.UP, ASSETS_LINK)
                .kpi("upkeep-cost", "Upkeep cost", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(l.cost_actual), 0)" + UPKEEP_DONE), Better.DOWN, ASSETS_LINK)
                .kpi("upkeep-open", "Upkeep jobs open now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + UPKEEP
                        + "AND l.status IN ('SCHEDULED', 'IN_PROGRESS', 'OVERDUE')"), ASSETS_LINK)
                .attention("upkeep-overdue", "Upkeep jobs past their date",
                        sql.number(query, "SELECT COUNT(*)" + UPKEEP + "AND l.status IN ('SCHEDULED', 'OVERDUE')"
                                + " AND l.scheduled_date < CURRENT_DATE"), Severity.CRITICAL, ASSETS_LINK)
                .attention("amc-expired", "Equipment whose maintenance contract has ended",
                        sql.number(query, "SELECT COUNT(*)" + ASSETS + "AND a.amc_expiry < CURRENT_DATE"),
                        Severity.CRITICAL, ASSETS_LINK)
                .attention("amc-ending", "Maintenance contracts ending in the next 30 days",
                        sql.number(query, "SELECT COUNT(*)" + ASSETS + within("a.amc_expiry", 30)), Severity.WARNING, ASSETS_LINK)
                .attention("warranty-ending", "Warranties ending in the next 30 days",
                        sql.number(query, "SELECT COUNT(*)" + ASSETS + within("a.warranty_expiry", 30)),
                        Severity.WARNING, ASSETS_LINK)
                .chart("upkeep", "Upkeep cost over time", ChartType.LINE, Unit.CURRENCY, "Cost",
                        sql.trend(query, byDay("l.completed_date", "SUM(l.cost_actual)", UPKEEP_DONE)))
                .chart("categories", "Equipment by type", ChartType.BAR, Unit.COUNT, "Equipment",
                        sql.points(query, "SELECT a.category, COUNT(*)" + ASSETS + "GROUP BY a.category ORDER BY 2 DESC"))
                .chart("cost-by-category", "Upkeep cost by type", ChartType.BAR, Unit.CURRENCY, "Cost",
                        sql.points(query, "SELECT a.category, SUM(l.cost_actual)" + UPKEEP_DONE
                                + "AND l.cost_actual > 0 GROUP BY a.category ORDER BY 2 DESC"))
                .chart("cover", "Maintenance contract cover", ChartType.DONUT, Unit.COUNT, "Equipment",
                        sql.points(query, "SELECT x.cover, COUNT(*) FROM (SELECT CASE"
                                + " WHEN a.amc_expiry IS NULL THEN 'No contract recorded'"
                                + " WHEN a.amc_expiry < CURRENT_DATE THEN 'Ended' ELSE 'Covered' END AS cover" + ASSETS
                                + ") x GROUP BY x.cover ORDER BY 2 DESC"))
                .table("cover-ending", "Contracts and warranties ended or ending within 60 days",
                        List.of(Column.text("name", "Equipment"), Column.text("location", "Location"),
                                Column.text("vendor", "Contract with"), Column.text("amc", "Contract ends"),
                                Column.text("warranty", "Warranty ends")),
                        sql.rows(query, "SELECT a.name AS name, a.location AS location, a.amc_vendor AS vendor,"
                                + " a.amc_expiry AS amc, a.warranty_expiry AS warranty" + ASSETS
                                + "AND (a.amc_expiry < LOCALTIMESTAMP + INTERVAL '60' DAY"
                                + " OR (a.warranty_expiry >= CURRENT_DATE"
                                + " AND a.warranty_expiry < LOCALTIMESTAMP + INTERVAL '60' DAY))"
                                + " ORDER BY COALESCE(a.amc_expiry, a.warranty_expiry) LIMIT 50"));
    }

    private void generator(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("hours", "Running time", Unit.HOURS,
                        sql.change(query, "SELECT COALESCE(SUM(r.duration_hours), 0)" + RUNS), Better.DOWN, GENERATOR_LINK)
                .kpi("outages", "Runs for power cuts", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + RUNS + "AND r.reason = 'GRID_OUTAGE'"), Better.DOWN, GENERATOR_LINK)
                .kpi("diesel", "Diesel used (litres)", Unit.COUNT,
                        sql.change(query, "SELECT COALESCE(SUM(r.diesel_consumed_liters), 0)" + RUNS), Better.DOWN, GENERATOR_LINK)
                .kpi("units", "Electricity generated (kWh)", Unit.COUNT,
                        sql.change(query, "SELECT COALESCE(SUM(r.units_generated_kwh), 0)" + RUNS), Better.NEITHER, GENERATOR_LINK)
                .kpi("fuel-cost", "Diesel bought", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(r.total_cost), 0)" + REFILLS), Better.DOWN, GENERATOR_LINK)
                .kpi("running", "Running now", Unit.COUNT, sql.number(query, "SELECT COUNT(*) FROM manacommunity.generator_assets g"
                        + " WHERE g.community_id = :communityId AND g.run_started_at IS NOT NULL"), GENERATOR_LINK)
                .chart("running-time", "Running time", ChartType.LINE, Unit.HOURS, "Hours",
                        sql.trend(query, byDay("r.start_time", "SUM(r.duration_hours)", RUNS)))
                .chart("fuel", "Diesel used and bought (litres)", ChartType.LINE, Unit.COUNT, List.of("Used", "Bought"),
                        sql.trend(query, byDay("r.start_time", "SUM(r.diesel_consumed_liters)", RUNS),
                                byDay("r.refill_date", "SUM(r.quantity_liters)", REFILLS)))
                .chart("reasons", "Why it ran", ChartType.BAR, Unit.HOURS, "Hours",
                        sql.points(query, "SELECT r.reason, SUM(r.duration_hours)" + RUNS
                                + "GROUP BY r.reason ORDER BY 2 DESC LIMIT 10"))
                .table("machines", "By generator",
                        List.of(Column.text("generator", "Generator"), new Column("runs", "Runs", Unit.COUNT),
                                new Column("hours", "Running time", Unit.HOURS),
                                new Column("litres", "Diesel (litres)", Unit.COUNT),
                                new Column("units", "Generated (kWh)", Unit.COUNT)),
                        sql.rows(query, "SELECT g.name AS generator, COUNT(*) AS runs, SUM(r.duration_hours) AS hours,"
                                + " SUM(r.diesel_consumed_liters) AS litres, SUM(r.units_generated_kwh) AS units"
                                + RUNS + "GROUP BY g.id, g.name ORDER BY hours DESC LIMIT 50"))
                .table("services", "Servicing in this period",
                        List.of(Column.text("serviced", "Date"), Column.text("generator", "Generator"),
                                Column.text("kind", "Service"), Column.text("vendor", "Done by"),
                                new Column("cost", "Cost", Unit.CURRENCY)),
                        sql.rows(query, "SELECT r.service_date AS serviced, g.name AS generator, r.service_type AS kind,"
                                + " r.vendor_name AS vendor, r.cost AS cost" + SERVICES
                                + "ORDER BY r.service_date DESC LIMIT 50"))
                .note("Figures come from the runs, refills and services logged. A run counts on the day it started.");
    }

    private void water(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("tankers", "Tanker deliveries", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + TANKERS), Better.DOWN, WATER_LINK)
                .kpi("tanker-water", "Tanker water (litres)", Unit.COUNT,
                        sql.change(query, "SELECT COALESCE(SUM(d.capacity_liters), 0)" + TANKERS), Better.DOWN, WATER_LINK)
                .kpi("tanker-cost", "Tanker cost", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(d.cost), 0)" + TANKERS), Better.DOWN, WATER_LINK)
                .kpi("tests", "Water tests", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + WATER_TESTS), Better.UP, WATER_LINK)
                .kpi("tests-safe", "Tests that were safe", Unit.PERCENT,
                        AnalyticsSql.percent(sql.change(query, "SELECT COUNT(*)" + WATER_TESTS + "AND q.status = 'SAFE'"),
                                sql.change(query, "SELECT COUNT(*)" + WATER_TESTS)), Better.UP, WATER_LINK)
                .kpi("pump-hours", "Pump running time", Unit.HOURS,
                        sql.change(query, "SELECT COALESCE(SUM(p.duration_hours), 0)" + PUMP_RUNS), Better.NEITHER, WATER_LINK)
                .attention("contaminated", "Water tests in this period that found contamination",
                        sql.number(query, "SELECT COUNT(*)" + WATER_TESTS + "AND q.status = 'CONTAMINATED'"),
                        Severity.CRITICAL, WATER_LINK)
                .attention("cleaning-overdue", "Tanks past their cleaning date",
                        sql.number(query, "SELECT COUNT(DISTINCT c.tank_id)" + TANK_CLEANING + "AND c.next_due_date < CURRENT_DATE"),
                        Severity.WARNING, WATER_LINK)
                .chart("tanker-trend", "Tanker water (litres)", ChartType.LINE, Unit.COUNT, "Litres",
                        sql.trend(query, byDay("d.delivery_date", "SUM(d.capacity_liters)", TANKERS)))
                .chart("tanker-vendors", "Tanker cost by supplier", ChartType.BAR, Unit.CURRENCY, "Cost",
                        sql.points(query, "SELECT d.vendor_name, SUM(d.cost)" + TANKERS
                                + "GROUP BY d.vendor_name ORDER BY 2 DESC LIMIT 10"))
                .chart("test-results", "Water test results", ChartType.DONUT, Unit.COUNT, "Tests",
                        sql.points(query, "SELECT q.status, COUNT(*)" + WATER_TESTS + "GROUP BY q.status ORDER BY 2 DESC"))
                .chart("treatment", "Treatment material used (kg)", ChartType.BAR, Unit.COUNT, "Kilograms",
                        sql.points(query, "SELECT t.operation_type, SUM(t.quantity_used_kg)"
                                + " FROM manacommunity.water_treatment_logs t WHERE t.community_id = :communityId"
                                + " AND t.log_date >= :from AND t.log_date < :to AND t.quantity_used_kg > 0"
                                + " GROUP BY t.operation_type ORDER BY 2 DESC LIMIT 10"))
                .table("recent-tests", "Latest water tests",
                        List.of(Column.text("tested", "Date"), Column.text("source", "Place"), Column.text("result", "Result"),
                                Column.text("ph", "pH"), Column.text("tds", "TDS (ppm)"),
                                Column.text("hardness", "Hardness (ppm)")),
                        sql.rows(query, "SELECT CAST(q.test_date AS DATE) AS tested, q.source_location AS source,"
                                + " q.status AS result, q.ph AS ph, q.tds_ppm AS tds, q.hardness_ppm AS hardness" + WATER_TESTS
                                + "ORDER BY q.test_date DESC LIMIT 50"));
    }

    private void stock(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String value = "SELECT COALESCE(SUM(ol.qty * ol.unit_price), 0)";
        report.kpi("items", "Items stocked", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + PRODUCTS), STOCK_LINK)
                .kpi("stock-value", "Value in hand", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(" + IN_HAND + " * i.unit_price), 0)" + PRODUCTS
                                + "AND " + IN_HAND + " > 0"), STOCK_LINK)
                .kpi("bought", "Bought", Unit.CURRENCY, sql.change(query, value + BOUGHT), Better.NEITHER, STOCK_LINK)
                .kpi("sold", "Sold or issued", Unit.CURRENCY, sql.change(query, value + SOLD), Better.NEITHER, STOCK_LINK)
                .kpi("orders-open", "Orders not yet fulfilled", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.retail_orders o"
                                + " WHERE o.community_id = :communityId AND o.status IN ('OPEN', 'PENDING')"), STOCK_LINK)
                .attention("out-of-stock", "Items out of stock", sql.number(query, "SELECT COUNT(*)" + PRODUCTS + OUT),
                        Severity.CRITICAL, STOCK_LINK)
                .attention("running-low", "Items at or below their reorder level",
                        sql.number(query, "SELECT COUNT(*)" + PRODUCTS + LOW), Severity.WARNING, STOCK_LINK)
                .chart("movement", "Bought and sold", ChartType.LINE, Unit.CURRENCY, List.of("Bought", "Sold or issued"),
                        sql.trend(query, byDay("o.order_date", "SUM(ol.qty * ol.unit_price)", BOUGHT),
                                byDay("o.order_date", "SUM(ol.qty * ol.unit_price)", SOLD)))
                .chart("value-by-category", "Value in hand by category", ChartType.BAR, Unit.CURRENCY, "Value",
                        sql.points(query, "SELECT i.category, SUM(" + IN_HAND + " * i.unit_price)" + PRODUCTS
                                + "AND " + IN_HAND + " > 0 GROUP BY i.category ORDER BY 2 DESC LIMIT 10"))
                .table("reorder", "Items to reorder",
                        List.of(Column.text("item", "Item"), Column.text("category", "Category"),
                                new Column("in_hand", "In hand", Unit.COUNT),
                                new Column("reorder_level", "Reorder level", Unit.COUNT)),
                        sql.rows(query, "SELECT i.name AS item, i.category AS category, " + IN_HAND + " AS in_hand,"
                                + " i.reorder_level AS reorder_level" + PRODUCTS + "AND (" + IN_HAND + " <= 0 OR " + IN_HAND
                                + " <= i.reorder_level) ORDER BY in_hand, i.name LIMIT 100"))
                .note("In hand is what was ordered in less what was sold or issued.");
    }

    private void procurement(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("requests", "Purchase requests raised", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REQUESTS_RAISED), Better.NEITHER, REQUESTS_LINK)
                .kpi("ordered", "Purchase orders placed", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(po.grand_total), 0)" + ORDERS_PLACED), Better.NEITHER, ORDERS_LINK)
                .kpi("quotations-open", "Quotation requests open now", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.procurement_rfqs f"
                                + " WHERE f.community_id = :communityId AND f.status IN ('OPEN', 'QUOTES_RECEIVED')"), ORDERS_LINK)
                .kpi("work-done", "Work orders completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + WORK_DONE), Better.UP, WORK_LINK)
                .kpi("work-open", "Work orders open now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + WORK_OPEN), WORK_LINK)
                .kpi("work-time", "Average time to complete a work order", Unit.HOURS,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (w.completed_at - w.created_at)) / 3600.0)" + WORK_DONE),
                        Better.DOWN, null)
                .attention("requests-waiting", "Purchase requests waiting for the committee",
                        sql.number(query, "SELECT COUNT(*)" + REQUESTS + "AND pr.status = 'REQUESTED'"),
                        Severity.WARNING, REQUESTS_LINK)
                .attention("delivery-late", "Purchase orders past their delivery date",
                        sql.number(query, "SELECT COUNT(*)" + PURCHASE_ORDERS + "AND po.status IN ('SENT', 'ACKNOWLEDGED', 'PARTIAL')"
                                + " AND po.delivery_deadline < CURRENT_DATE"), Severity.CRITICAL, ORDERS_LINK)
                .attention("work-late", "Work orders past their planned date",
                        sql.number(query, "SELECT COUNT(*)" + WORK_OPEN + "AND w.scheduled_date < CURRENT_DATE"),
                        Severity.WARNING, WORK_LINK)
                .attention("contracts-ending", "Vendor contracts ending in the next 30 days",
                        sql.number(query, "SELECT COUNT(*)" + CONTRACTS + within("c.end_date", 30)), Severity.WARNING, CONTRACTS_LINK)
                .chart("work", "Work orders raised and completed", ChartType.LINE, Unit.COUNT, List.of("Raised", "Completed"),
                        sql.trend(query, byDay("w.created_at", "COUNT(*)", WORK_RAISED),
                                byDay("w.completed_at", "COUNT(*)", WORK_DONE)))
                .chart("request-stages", "Stage of purchase requests raised", ChartType.BAR, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT pr.status, COUNT(*)" + REQUESTS_RAISED + "GROUP BY pr.status ORDER BY 2 DESC"))
                .chart("suppliers", "Purchase orders by supplier", ChartType.BAR, Unit.CURRENCY, "Value",
                        sql.points(query, "SELECT sp.business_name, SUM(po.grand_total)" + ORDERS_PLACED
                                + "GROUP BY sp.id, sp.business_name ORDER BY 2 DESC LIMIT 10"))
                .chart("work-types", "Work orders raised by type", ChartType.BAR, Unit.COUNT, "Work orders",
                        sql.points(query, "SELECT w.type, COUNT(*)" + WORK_RAISED + "GROUP BY w.type ORDER BY 2 DESC"))
                .table("contracts", "Vendor contracts ended or ending within 60 days",
                        List.of(Column.text("title", "Contract"), Column.text("vendor", "Vendor"), Column.text("ends", "Ends"),
                                new Column("amount", "Value", Unit.CURRENCY)),
                        sql.rows(query, "SELECT c.title AS title, v.business_name AS vendor, c.end_date AS ends, c.value AS amount"
                                + CONTRACTS + "AND c.end_date < LOCALTIMESTAMP + INTERVAL '60' DAY ORDER BY c.end_date LIMIT 50"));
    }

    /** From today up to the given number of days ahead. */
    private static String within(String date, int days) {
        return "AND " + date + " >= CURRENT_DATE AND " + date + " < LOCALTIMESTAMP + INTERVAL '" + days + "' DAY ";
    }

    private static String byDay(String time, String figure, String from) {
        return "SELECT CAST(" + time + " AS DATE), " + figure + from + "GROUP BY CAST(" + time + " AS DATE)";
    }
}
