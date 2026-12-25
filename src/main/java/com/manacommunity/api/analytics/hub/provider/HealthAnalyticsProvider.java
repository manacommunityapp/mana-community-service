package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsModule;
import com.manacommunity.api.analytics.hub.AnalyticsModule.Page;
import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Better;
import com.manacommunity.api.analytics.hub.AnalyticsReport.ChartType;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Severity;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Unit;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.constants.PermissionConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Society health services, diagnostics SLA adherence, wellness sessions and community member insurance policies.
 * Enforces strict privacy: no patient names, symptoms, conditions or medical records are returned, and all
 * health/wellness category breakdowns suppress groups smaller than 5 ({@code HAVING COUNT(*) >= 5}).
 * Unpopulated/stub health tables (care journeys, benefit usage, patient consent, health camps) are omitted.
 */
@Component
@RequiredArgsConstructor
public class HealthAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "health", "Health and wellness", "Community",
            "Aggregate clinic appointments, lab collections, diagnostics SLA, wellness and insurance",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_HEALTH, ModuleConstants.MODULE_INSURANCE),
            List.of(PermissionConstants.VIEW_ADMIN, PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("overview", "Overview", "Clinic consultations, home labs, medicine orders and wellness"),
                    new Page("care-ops", "Ambulance, IPD and SLA", "Emergency transport, admissions and diagnostics SLAs"),
                    new Page("wellness", "Wellness", "Resident wellness appointments and community challenges"),
                    new Page("insurance", "Insurance", "Declared and verified community insurance policies")));

    private static final String APPTS = " FROM manacommunity.health_appointment a WHERE a.tenant_id = :communityId ";
    private static final String APPTS_PERIOD = APPTS + "AND a.created_at >= :from AND a.created_at < :to ";
    private static final String LABS = " FROM manacommunity.health_lab_home_collection l WHERE l.tenant_id = :communityId ";
    private static final String LABS_PERIOD = LABS + "AND l.created_at >= :from AND l.created_at < :to ";
    private static final String MEDS = " FROM manacommunity.health_medicine_order m WHERE m.tenant_id = :communityId ";
    private static final String MEDS_PERIOD = MEDS + "AND m.created_at >= :from AND m.created_at < :to ";
    private static final String AMBULANCE = " FROM manacommunity.health_ambulance_booking b WHERE b.tenant_id = :communityId ";
    private static final String AMB_PERIOD = AMBULANCE + "AND b.created_at >= :from AND b.created_at < :to ";
    private static final String IPD = " FROM manacommunity.health_ipd_admission ipd WHERE ipd.tenant_id = :communityId ";
    private static final String IPD_PERIOD = IPD + "AND ipd.created_at >= :from AND ipd.created_at < :to ";
    private static final String SLA = " FROM manacommunity.diagnostics_sla s WHERE s.community_id = :communityId "
            + "AND s.created_at >= :from AND s.created_at < :to ";
    private static final String WELLNESS = " FROM manacommunity.wellness_appointment w WHERE w.community_id = :communityId ";
    private static final String WELLNESS_PERIOD = WELLNESS + "AND w.created_at >= :from AND w.created_at < :to ";
    private static final String CHALLENGES = " FROM manacommunity.wellness_challenge ch WHERE ch.community_id = :communityId ";
    private static final String POLICIES = " FROM manacommunity.insurance_policy p WHERE p.community_id = :communityId ";

    private static final String HEALTH_LINK = "/healthcare";
    private static final String OPS_LINK = "/healthcare-ops";
    private static final String WELLNESS_LINK = "/wellness";
    private static final String INSURANCE_LINK = "/insurance";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "care-ops" -> careOps(query, report);
            case "wellness" -> wellness(query, report);
            case "insurance" -> insurance(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("appointments", "Clinic and video consultations", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + APPTS_PERIOD
                                + "AND a.status NOT IN ('CANCELLED', 'NO_SHOW')"), Better.UP, HEALTH_LINK)
                .kpi("lab-collections", "Home lab collections", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + LABS_PERIOD + "AND l.status <> 'CANCELLED'"),
                        Better.UP, HEALTH_LINK)
                .kpi("medicine-orders", "Medicine orders", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + MEDS_PERIOD + "AND m.status <> 'CANCELLED'"),
                        Better.UP, HEALTH_LINK)
                .kpi("wellness", "Wellness consultations", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + WELLNESS_PERIOD + "AND w.status <> 'CANCELLED'"),
                        Better.UP, WELLNESS_LINK)
                .attention("sla-breaches", "Diagnostics reports breaching promised SLA",
                        sql.number(query, "SELECT COUNT(*)" + SLA + "AND s.breach = TRUE"),
                        Severity.WARNING, OPS_LINK)
                .chart("trend", "Health and wellness activity", ChartType.LINE, Unit.COUNT,
                        List.of("Consultations", "Wellness sessions"),
                        sql.trend(query,
                                "SELECT CAST(a.created_at AS DATE), COUNT(*)" + APPTS_PERIOD
                                        + "AND a.status <> 'CANCELLED' GROUP BY CAST(a.created_at AS DATE)",
                                "SELECT CAST(w.created_at AS DATE), COUNT(*)" + WELLNESS_PERIOD
                                        + "AND w.status <> 'CANCELLED' GROUP BY CAST(w.created_at AS DATE)"))
                .chart("consult-mode", "Consultation mode (groups of 5+)", ChartType.DONUT, Unit.COUNT, "Consultations",
                        sql.points(query, "SELECT a.mode, COUNT(*)" + APPTS_PERIOD
                                + "AND a.status <> 'CANCELLED' GROUP BY a.mode HAVING COUNT(*) >= 5 ORDER BY 2 DESC"))
                .note("To protect resident medical privacy, categories with fewer than 5 records are suppressed and no patient-level details are shown.");
    }

    private void careOps(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change slaTotal = sql.change(query, "SELECT COUNT(*)" + SLA);
        AnalyticsSql.Change slaOnTime = sql.change(query,
                "SELECT COUNT(*)" + SLA + "AND s.report_delivered_at IS NOT NULL AND s.breach = FALSE");
        report.kpi("ambulance", "Ambulance dispatches", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + AMB_PERIOD + "AND b.status <> 'CANCELLED'"),
                        Better.NEITHER, OPS_LINK)
                .kpi("ipd", "IPD coordination requests", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + IPD_PERIOD + "AND ipd.status <> 'CANCELLED'"),
                        Better.NEITHER, OPS_LINK)
                .kpi("sla-rate", "Diagnostics SLA met", Unit.PERCENT,
                        AnalyticsSql.percent(slaOnTime, slaTotal), Better.UP, OPS_LINK)
                .kpi("sla-escalated", "Escalated lab reports", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + SLA + "AND s.escalated = TRUE"),
                        Better.DOWN, OPS_LINK)
                .chart("ambulance-type", "Ambulance bookings by vehicle type (groups of 5+)", ChartType.BAR,
                        Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT b.vehicle_type, COUNT(*)" + AMB_PERIOD
                                + "GROUP BY b.vehicle_type HAVING COUNT(*) >= 5 ORDER BY 2 DESC"))
                .chart("sla-category", "Diagnostics volume by test group (groups of 5+)", ChartType.BAR,
                        Unit.COUNT, "Orders",
                        sql.points(query, "SELECT s.test_category, COUNT(*)" + SLA
                                + "GROUP BY s.test_category HAVING COUNT(*) >= 5 ORDER BY 2 DESC"))
                .note("Groups smaller than 5 are hidden to protect patient confidentiality. Stub health camp and dental/surgery tables are excluded.");
    }

    private void wellness(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("sessions", "Wellness consultations", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + WELLNESS_PERIOD + "AND w.status <> 'CANCELLED'"),
                        Better.UP, WELLNESS_LINK)
                .kpi("fees", "Wellness consultation fees", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(w.fee, 0)), 0)" + WELLNESS_PERIOD
                                + "AND w.status <> 'CANCELLED'"), Better.NEITHER, WELLNESS_LINK)
                .kpi("challenges", "Society wellness challenges", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + CHALLENGES + "AND ch.end_date >= CURRENT_DATE"),
                        WELLNESS_LINK)
                .chart("modes", "Sessions by mode (groups of 5+)", ChartType.DONUT, Unit.COUNT, "Sessions",
                        sql.points(query, "SELECT w.session_mode, COUNT(*)" + WELLNESS_PERIOD
                                + "AND w.status <> 'CANCELLED' GROUP BY w.session_mode HAVING COUNT(*) >= 5 ORDER BY 2 DESC"))
                .chart("trend", "Daily wellness bookings", ChartType.LINE, Unit.COUNT, "Sessions",
                        sql.trend(query, "SELECT CAST(w.created_at AS DATE), COUNT(*)" + WELLNESS_PERIOD
                                + "AND w.status <> 'CANCELLED' GROUP BY CAST(w.created_at AS DATE)"))
                .note("Wellness session mode breakdown hides categories with fewer than 5 bookings.");
    }

    private void insurance(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("active", "Active member policies", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + POLICIES
                                + "AND p.status IN ('ACTIVE_DECLARED', 'ACTIVE_VERIFIED')"), INSURANCE_LINK)
                .kpi("verified", "Partner-verified policies", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + POLICIES + "AND p.status = 'ACTIVE_VERIFIED'"),
                        INSURANCE_LINK)
                .kpi("sum-insured", "Total sum insured", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(COALESCE(p.sum_insured, 0)), 0)" + POLICIES
                                + "AND p.status IN ('ACTIVE_DECLARED', 'ACTIVE_VERIFIED')"), INSURANCE_LINK)
                .kpi("added", "Policies recorded in period", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + POLICIES
                                + "AND p.created_at >= :from AND p.created_at < :to"), Better.UP, INSURANCE_LINK)
                .chart("category", "Policies by category (groups of 5+)", ChartType.BAR, Unit.COUNT, "Policies",
                        sql.points(query, "SELECT p.category, COUNT(*)" + POLICIES
                                + "GROUP BY p.category HAVING COUNT(*) >= 5 ORDER BY 2 DESC"))
                .chart("status", "Policies by status (groups of 5+)", ChartType.DONUT, Unit.COUNT, "Policies",
                        sql.points(query, "SELECT p.status, COUNT(*)" + POLICIES
                                + "GROUP BY p.status HAVING COUNT(*) >= 5 ORDER BY 2 DESC"))
                .note("Policy numbers, insurer contacts and individual member names are never exposed.");
    }
}
