package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsModule;
import com.manacommunity.api.analytics.hub.AnalyticsModule.Page;
import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Better;
import com.manacommunity.api.analytics.hub.AnalyticsReport.ChartType;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Column;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Unit;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.constants.PermissionConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Society jobs board: openings posted, job types, referral share and aggregate applicant volume.
 * Applicant resumes and contact details are excluded.
 */
@Component
@RequiredArgsConstructor
public class JobsAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "jobs", "Jobs", "Lifestyle",
            "Community job openings, referral roles and aggregate applications",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_JOBS),
            List.of(PermissionConstants.CREATE_JOB, PermissionConstants.VIEW_ADMIN),
            List.of(
                    new Page("overview", "Overview", "Active job openings, new posts and application volume"),
                    new Page("postings", "Job postings", "Job types, referral roles and company activity"),
                    new Page("applications", "Applications", "Application volume, statuses and referral share")));

    private static final String JOBS = " FROM manacommunity.job j WHERE j.community_id = :communityId ";
    private static final String JOBS_PERIOD = JOBS + "AND j.created_at >= :from AND j.created_at < :to ";
    private static final String APPS = " FROM manacommunity.job_application a"
            + " JOIN manacommunity.job j ON j.id = a.job_id WHERE j.community_id = :communityId ";
    private static final String APPS_PERIOD = APPS + "AND a.applied_at >= :from AND a.applied_at < :to ";
    private static final String LINK = "/jobs";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "postings" -> postings(query, report);
            case "applications" -> applications(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("active", "Active openings now", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + JOBS + "AND j.status = 'ACTIVE'"), LINK)
                .kpi("posted", "Jobs posted", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + JOBS_PERIOD), Better.UP, LINK)
                .kpi("applications", "Applications received", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + APPS_PERIOD), Better.UP, LINK)
                .kpi("filled", "Roles filled", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + JOBS_PERIOD + "AND j.status = 'FILLED'"),
                        Better.UP, LINK)
                .chart("trend", "Job postings and applications", ChartType.LINE, Unit.COUNT,
                        List.of("Jobs posted", "Applications"),
                        sql.trend(query,
                                "SELECT CAST(j.created_at AS DATE), COUNT(*)" + JOBS_PERIOD
                                        + "GROUP BY CAST(j.created_at AS DATE)",
                                "SELECT CAST(a.applied_at AS DATE), COUNT(*)" + APPS_PERIOD
                                        + "GROUP BY CAST(a.applied_at AS DATE)"))
                .chart("status", "Postings by status", ChartType.DONUT, Unit.COUNT, "Jobs",
                        sql.points(query, "SELECT j.status, COUNT(*)" + JOBS + "GROUP BY j.status ORDER BY 2 DESC"));
    }

    private void postings(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change posted = sql.change(query, "SELECT COUNT(*)" + JOBS_PERIOD);
        AnalyticsSql.Change referrals = sql.change(query,
                "SELECT COUNT(*)" + JOBS_PERIOD + "AND j.is_referral = TRUE");
        report.kpi("posted", "Openings posted", Unit.COUNT, posted, Better.UP, LINK)
                .kpi("referrals", "Resident referral posts", Unit.COUNT, referrals, Better.UP, LINK)
                .kpi("referral-share", "Referral share", Unit.PERCENT,
                        AnalyticsSql.percent(referrals, posted), Better.UP, LINK)
                .kpi("closed", "Closed without fill", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + JOBS_PERIOD + "AND j.status = 'CLOSED'"),
                        Better.NEITHER, LINK)
                .chart("by-type", "Openings by job type", ChartType.BAR, Unit.COUNT, "Openings",
                        sql.points(query, "SELECT j.job_type, COUNT(*)" + JOBS_PERIOD
                                + "GROUP BY j.job_type ORDER BY 2 DESC"))
                .table("roles", "Recent openings and applicant counts",
                        List.of(Column.text("title", "Role"), Column.text("company", "Company"),
                                Column.text("status", "Status"),
                                new Column("applicants", "Applicants", Unit.COUNT)),
                        sql.rows(query, "SELECT j.title AS title, COALESCE(j.company, '-') AS company,"
                                + " j.status AS status, COUNT(a.id) AS applicants"
                                + " FROM manacommunity.job j"
                                + " LEFT JOIN manacommunity.job_application a ON a.job_id = j.id"
                                + " WHERE j.community_id = :communityId AND j.created_at >= :from AND j.created_at < :to"
                                + " GROUP BY j.id, j.title, j.company, j.status ORDER BY applicants DESC LIMIT 100"));
    }

    private void applications(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("total", "Applications received", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + APPS_PERIOD), Better.UP, LINK)
                .kpi("pending", "Pending review", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + APPS + "AND a.status = 'PENDING'"), LINK)
                .kpi("referral-apps", "Applications to referral roles", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + APPS_PERIOD + "AND j.is_referral = TRUE"),
                        Better.UP, LINK)
                .chart("status", "Applications by status", ChartType.DONUT, Unit.COUNT, "Applications",
                        sql.points(query, "SELECT a.status, COUNT(*)" + APPS_PERIOD + "GROUP BY a.status ORDER BY 2 DESC"))
                .chart("trend", "Daily application volume", ChartType.LINE, Unit.COUNT, "Applications",
                        sql.trend(query, "SELECT CAST(a.applied_at AS DATE), COUNT(*)" + APPS_PERIOD
                                + "GROUP BY CAST(a.applied_at AS DATE)"))
                .note("Applicant resumes, cover notes and personal emails are omitted.");
    }
}
