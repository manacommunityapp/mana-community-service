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
import com.manacommunity.api.constants.permissions.ServicePlatformPermissions;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Interior projects and resident service requests, provider quotes, milestone releases and site visits.
 * Unscoped wishlist/saved-inspiration tables ({@code interior_saved_designer}, {@code interior_saved_inspiration})
 * have no {@code community_id} and are excluded.
 */
@Component
@RequiredArgsConstructor
public class InteriorsAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "interiors", "Interiors and services", "Services",
            "Service requests, designer quotes, payment milestones, site visits and providers",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_SERVICE_PLATFORM),
            List.of(
                    ServicePlatformPermissions.MANAGE_SERVICE_PROVIDERS,
                    ServicePlatformPermissions.MANAGE_SERVICE_REQUESTS,
                    PermissionConstants.VIEW_ADMIN),
            List.of(
                    new Page("overview", "Overview", "Service requests, active projects, quotes and providers"),
                    new Page("quotes", "Quotes", "Provider quotes, revision requests and acceptance rate"),
                    new Page("milestones", "Milestones and changes", "Interior milestone releases and scope change requests"),
                    new Page("providers", "Providers and site visits", "Provider verification, invitations and visit completions")));

    private static final String REQUESTS = " FROM manacommunity.service_request sr WHERE sr.community_id = :communityId ";
    private static final String REQ_PERIOD = REQUESTS + "AND sr.created_at >= :from AND sr.created_at < :to ";
    private static final String QUOTES = " FROM manacommunity.sp_service_quote q"
            + " JOIN manacommunity.service_request sr ON sr.id = q.service_request_id"
            + " WHERE sr.community_id = :communityId ";
    private static final String QUOTES_PERIOD = QUOTES + "AND q.created_at >= :from AND q.created_at < :to ";
    private static final String MILESTONES = " FROM manacommunity.interior_payment_milestone m"
            + " JOIN manacommunity.service_request sr ON sr.id = m.service_request_id"
            + " WHERE sr.community_id = :communityId ";
    private static final String CHANGES = " FROM manacommunity.interior_change_request ch"
            + " JOIN manacommunity.service_request sr ON sr.id = ch.service_request_id"
            + " WHERE sr.community_id = :communityId ";
    private static final String VISITS = " FROM manacommunity.interior_site_visit v"
            + " JOIN manacommunity.service_request sr ON sr.id = v.service_request_id"
            + " WHERE sr.community_id = :communityId ";
    private static final String PROVIDERS = " FROM manacommunity.service_provider sp WHERE sp.community_id = :communityId ";

    private static final String LINK = "/services/interiors";
    private static final String PROJECTS_LINK = "/services/interiors/projects";
    private static final String VENDORS_LINK = "/services/interiors/vendors";
    private static final String ADMIN_LINK = "/services/admin";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "quotes" -> quotes(query, report);
            case "milestones" -> milestones(query, report);
            case "providers" -> providers(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("submitted", "Service requests submitted", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REQ_PERIOD + "AND sr.status <> 'DRAFT'"),
                        Better.UP, LINK)
                .kpi("in-progress", "Active projects in progress", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + REQUESTS
                                + "AND sr.status IN ('ASSIGNED', 'IN_PROGRESS')"), PROJECTS_LINK)
                .kpi("quotes", "Quotes received", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + QUOTES_PERIOD), Better.UP, PROJECTS_LINK)
                .kpi("verified-providers", "Verified providers", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + PROVIDERS + "AND sp.verification_status = 'VERIFIED'"),
                        VENDORS_LINK)
                .attention("disputed", "Service requests currently disputed",
                        sql.number(query, "SELECT COUNT(*)" + REQUESTS + "AND sr.status = 'DISPUTED'"),
                        Severity.CRITICAL, ADMIN_LINK)
                .chart("trend", "Requests and quotes", ChartType.LINE, Unit.COUNT,
                        List.of("Requests", "Quotes"),
                        sql.trend(query,
                                "SELECT CAST(sr.created_at AS DATE), COUNT(*)" + REQ_PERIOD
                                        + "AND sr.status <> 'DRAFT' GROUP BY CAST(sr.created_at AS DATE)",
                                "SELECT CAST(q.created_at AS DATE), COUNT(*)" + QUOTES_PERIOD
                                        + "GROUP BY CAST(q.created_at AS DATE)"))
                .chart("status", "Requests by status", ChartType.DONUT, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT sr.status, COUNT(*)" + REQ_PERIOD + "GROUP BY sr.status ORDER BY 2 DESC"))
                .note("Saved designers and inspirations are personal wishlist items without society scope and are omitted.");
    }

    private void quotes(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change submitted = sql.change(query, "SELECT COUNT(*)" + QUOTES_PERIOD);
        AnalyticsSql.Change accepted = sql.change(query,
                "SELECT COUNT(*)" + QUOTES_PERIOD + "AND q.status = 'ACCEPTED'");
        report.kpi("submitted", "Quotes submitted", Unit.COUNT, submitted, Better.UP, PROJECTS_LINK)
                .kpi("accepted", "Quotes accepted", Unit.COUNT, accepted, Better.UP, PROJECTS_LINK)
                .kpi("accept-rate", "Quote acceptance rate", Unit.PERCENT,
                        AnalyticsSql.percent(accepted, submitted), Better.UP, PROJECTS_LINK)
                .kpi("revisions", "Quotes with revision requests", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + QUOTES_PERIOD + "AND q.revision_requested = TRUE"),
                        Better.DOWN, PROJECTS_LINK)
                .kpi("avg-quote", "Average quoted amount", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(ROUND(AVG(q.quoted_amount), 2), 0)" + QUOTES_PERIOD),
                        PROJECTS_LINK)
                .chart("status", "Quotes by status", ChartType.DONUT, Unit.COUNT, "Quotes",
                        sql.points(query, "SELECT q.status, COUNT(*)" + QUOTES_PERIOD + "GROUP BY q.status ORDER BY 2 DESC"))
                .chart("breakdown", "Accepted value components", ChartType.BAR, Unit.CURRENCY, "Amount",
                        sql.points(query, "SELECT v.label, v.total FROM ("
                                + "SELECT 'Material' AS label, COALESCE(SUM(q.material_allowance), 0) AS total"
                                + QUOTES_PERIOD + "AND q.status = 'ACCEPTED' UNION ALL "
                                + "SELECT 'Labor' AS label, COALESCE(SUM(q.labor_amount), 0) AS total"
                                + QUOTES_PERIOD + "AND q.status = 'ACCEPTED' UNION ALL "
                                + "SELECT 'Tax' AS label, COALESCE(SUM(q.tax_amount), 0) AS total"
                                + QUOTES_PERIOD + "AND q.status = 'ACCEPTED') v"));
    }

    private void milestones(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("released", "Milestone payouts released", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(m.amount), 0)" + MILESTONES
                                + "AND m.released_at >= :from AND m.released_at < :to"), Better.NEITHER, PROJECTS_LINK)
                .kpi("authorized", "Authorized in escrow", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(m.amount), 0)" + MILESTONES
                                + "AND m.authorized_at IS NOT NULL AND m.released_at IS NULL"), PROJECTS_LINK)
                .kpi("scheduled", "Scheduled milestone value", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(m.amount), 0)" + MILESTONES
                                + "AND m.status = 'SCHEDULED'"), PROJECTS_LINK)
                .kpi("change-requests", "Pending change requests", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + CHANGES + "AND ch.status = 'PENDING'"), PROJECTS_LINK)
                .chart("milestone-status", "Milestones by status", ChartType.DONUT, Unit.COUNT, "Milestones",
                        sql.points(query, "SELECT m.status, COUNT(*)" + MILESTONES + "GROUP BY m.status ORDER BY 2 DESC"))
                .chart("change-status", "Change requests by status", ChartType.BAR, Unit.COUNT, "Change requests",
                        sql.points(query, "SELECT ch.status, COUNT(*)" + CHANGES
                                + "AND ch.created_at >= :from AND ch.created_at < :to GROUP BY ch.status ORDER BY 2 DESC"));
    }

    private void providers(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("total", "Registered providers", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + PROVIDERS), VENDORS_LINK)
                .kpi("verified", "Verified providers", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + PROVIDERS + "AND sp.verification_status = 'VERIFIED'"),
                        VENDORS_LINK)
                .kpi("site-visits", "Site visits requested", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + VISITS
                                + "AND v.created_at >= :from AND v.created_at < :to"), Better.UP, PROJECTS_LINK)
                .kpi("visits-completed", "Site visits completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + VISITS
                                + "AND v.completed_at >= :from AND v.completed_at < :to"), Better.UP, PROJECTS_LINK)
                .chart("verification", "Provider verification status", ChartType.DONUT, Unit.COUNT, "Providers",
                        sql.points(query, "SELECT sp.verification_status, COUNT(*)" + PROVIDERS
                                + "GROUP BY sp.verification_status ORDER BY 2 DESC"))
                .chart("provider-type", "Providers by type", ChartType.BAR, Unit.COUNT, "Providers",
                        sql.points(query, "SELECT sp.provider_type, COUNT(*)" + PROVIDERS
                                + "GROUP BY sp.provider_type ORDER BY 2 DESC"))
                .table("top-providers", "Providers by completed jobs",
                        List.of(Column.text("name", "Provider"), Column.text("status", "Verification"),
                                new Column("jobs", "Jobs completed", Unit.COUNT),
                                new Column("rating", "Average rating", Unit.COUNT)),
                        sql.rows(query, "SELECT COALESCE(sp.business_name, 'Provider') AS name,"
                                + " sp.verification_status AS status, COALESCE(sp.total_jobs_completed, 0) AS jobs,"
                                + " COALESCE(sp.avg_rating, 0) AS rating"
                                + PROVIDERS + "ORDER BY COALESCE(sp.total_jobs_completed, 0) DESC LIMIT 100"));
    }
}
