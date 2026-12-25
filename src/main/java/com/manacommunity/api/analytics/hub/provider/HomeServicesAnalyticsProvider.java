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
import com.manacommunity.api.constants.permissions.HomeServicePermissions;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** Help at home: bookings, helpers and their ratings, service requests, daily help, vehicle care and pets. */
@Component
@RequiredArgsConstructor
public class HomeServicesAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "home-services", "Home services", "Services", "Home help, service requests, daily help, vehicle care and pets",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_HOME_SERVICES, ModuleConstants.MODULE_SERVICE_PLATFORM),
            List.of(HomeServicePermissions.ADMIN_HOME_SERVICE, HomeServicePermissions.MANAGE_WORKER,
                    PermissionConstants.VIEW_ADMIN),
            List.of(
                    new Page("bookings", "Home help", "Helpers booked, visits completed and cancelled"),
                    new Page("helpers", "Helpers", "Checks, workload, ratings and reports"),
                    new Page("requests", "Service requests", "Repairs and instant help asked for and completed"),
                    new Page("daily-help", "Daily help", "Domestic staff and their attendance"),
                    new Page("vehicle-care", "Vehicle care", "Washes and other vehicle services"),
                    new Page("pets", "Pets", "Pets registered and vaccinations due")));

    /** The home help tables keep the community id as text. */
    private static final String IN_COMMUNITY = ".community_id = CAST(:communityId AS VARCHAR) ";
    private static final String BOOKINGS = " FROM manacommunity.home_service_bookings b WHERE b" + IN_COMMUNITY;
    private static final String BOOKED = BOOKINGS + "AND b.created_at >= :from AND b.created_at < :to ";
    private static final String BOOKING_DONE =
            BOOKINGS + "AND b.status = 'COMPLETED' AND b.completed_at >= :from AND b.completed_at < :to ";
    private static final String BOOKING_CANCELLED = "AND b.status IN ('CANCELLED_BY_RESIDENT', 'CANCELLED_BY_WORKER', 'REJECTED') ";
    private static final String HELPERS =
            " FROM manacommunity.home_service_workers w WHERE w.is_active = TRUE AND w" + IN_COMMUNITY;
    private static final String REVIEWS = " FROM manacommunity.home_service_reviews r"
            + " JOIN manacommunity.home_service_workers w ON w.id = r.reviewee_worker_id WHERE w" + IN_COMMUNITY
            + "AND r.created_at >= :from AND r.created_at < :to ";
    private static final String REPORTS = " FROM manacommunity.home_service_reports p WHERE p" + IN_COMMUNITY
            + "AND p.created_at >= :from AND p.created_at < :to ";

    private static final String REQUESTS = " FROM manacommunity.service_request s"
            + " WHERE s.community_id = :communityId AND s.status <> 'DRAFT' ";
    private static final String REQUESTED = REQUESTS + "AND s.created_at >= :from AND s.created_at < :to ";
    private static final String JOBS_DONE = " FROM manacommunity.work_order o WHERE o.community_id = :communityId"
            + " AND o.status = 'COMPLETED' AND o.actual_end >= :from AND o.actual_end < :to ";
    private static final String INSTANT = " FROM manacommunity.insta_help_booking i WHERE i.community_id = :communityId"
            + " AND i.booked_at >= :from AND i.booked_at < :to ";

    private static final String STAFF = " FROM manacommunity.domestic_staff d"
            + " WHERE d.community_id = :communityId AND d.status <> 'TERMINATED' ";
    private static final String ATTENDANCE = " FROM manacommunity.staff_attendance t"
            + " JOIN manacommunity.domestic_staff d ON d.id = t.staff_id WHERE d.community_id = :communityId"
            + " AND t.date >= :from AND t.date < :to ";
    private static final String PRESENT = "AND t.status IN ('CHECKED_IN', 'CHECKED_OUT') ";
    private static final String AWAY = "AND t.status IN ('ABSENT', 'ON_LEAVE') ";

    /** Vehicle care bookings that went through payment. */
    private static final String VEHICLE = " FROM manacommunity.vehicle_care_booking v"
            + " JOIN manacommunity.vehicle_service_catalog g ON g.id = v.service_id"
            + " WHERE v.community_id = :communityId AND v.status <> 'PENDING_PAYMENT'"
            + " AND v.created_at >= :from AND v.created_at < :to ";
    private static final String VEHICLE_KEPT = VEHICLE + "AND v.status NOT IN ('CANCELLED', 'NO_SHOW') ";

    private static final String PETS = " FROM manacommunity.pet p WHERE p.community_id = :communityId AND p.status = 'ACTIVE' ";

    private static final String LINK = "/home-services";
    private static final String ADMIN_LINK = "/home-services/admin";
    private static final String REPORTS_LINK = "/home-services/reports";
    private static final String REQUESTS_LINK = "/services/admin";
    private static final String DAILY_HELP_LINK = "/daily-help";
    private static final String VEHICLE_LINK = "/vehicle-care";
    private static final String PETS_LINK = "/pets";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "bookings" -> bookings(query, report);
            case "helpers" -> helpers(query, report);
            case "requests" -> requests(query, report);
            case "daily-help" -> dailyHelp(query, report);
            case "vehicle-care" -> vehicleCare(query, report);
            case "pets" -> pets(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void bookings(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change booked = sql.change(query, "SELECT COUNT(*)" + BOOKED);
        report.kpi("booked", "Bookings made", Unit.COUNT, booked, Better.UP, LINK)
                .kpi("completed", "Bookings completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + BOOKING_DONE), Better.UP, LINK)
                .kpi("cancelled", "Bookings cancelled or refused", Unit.PERCENT,
                        AnalyticsSql.percent(sql.change(query, "SELECT COUNT(*)" + BOOKED + BOOKING_CANCELLED), booked),
                        Better.DOWN, LINK)
                .kpi("active", "In progress or confirmed now", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + BOOKINGS + "AND b.status IN ('CONFIRMED', 'IN_PROGRESS')"), LINK)
                .kpi("wanted", "Requirements posted", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*) FROM manacommunity.home_service_requirements q WHERE q" + IN_COMMUNITY
                                + "AND q.created_at >= :from AND q.created_at < :to"), Better.NEITHER, "/home-services/requirements")
                .attention("waiting", "Bookings waiting more than a day for the helper to accept",
                        sql.number(query, "SELECT COUNT(*)" + BOOKINGS + "AND b.status = 'REQUESTED'"
                                + " AND b.created_at < LOCALTIMESTAMP - INTERVAL '1' DAY"), Severity.WARNING, LINK)
                .chart("trend", "Bookings made and completed", ChartType.LINE, Unit.COUNT, List.of("Made", "Completed"),
                        sql.trend(query, byDay("b.created_at", "COUNT(*)", BOOKED),
                                byDay("b.completed_at", "COUNT(*)", BOOKING_DONE)))
                .chart("status", "Status of bookings made", ChartType.DONUT, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT b.status, COUNT(*)" + BOOKED + "GROUP BY b.status ORDER BY 2 DESC"))
                .chart("categories", "Bookings by service", ChartType.BAR, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT c.name, COUNT(*) FROM manacommunity.home_service_bookings b"
                                + " LEFT JOIN manacommunity.home_service_categories c ON c.id = b.category_id WHERE b" + IN_COMMUNITY
                                + "AND b.created_at >= :from AND b.created_at < :to GROUP BY c.name ORDER BY 2 DESC LIMIT 10"))
                .chart("kinds", "One visit or regular", ChartType.BAR, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT b.booking_type, COUNT(*)" + BOOKED + "GROUP BY b.booking_type ORDER BY 2 DESC"));
    }

    private void helpers(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("helpers", "Active helpers", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + HELPERS), ADMIN_LINK)
                .kpi("verified", "Helpers verified", Unit.PERCENT,
                        AnalyticsSql.percent(sql.number(query, "SELECT COUNT(*)" + HELPERS + "AND w.verification_status = 'VERIFIED'"),
                                sql.number(query, "SELECT COUNT(*)" + HELPERS)), ADMIN_LINK)
                .kpi("rating", "Average rating given", Unit.RATING,
                        sql.change(query, "SELECT AVG(r.rating)" + REVIEWS), Better.UP, "/home-services/reviews")
                .kpi("reviews", "Reviews given", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REVIEWS), Better.UP, "/home-services/reviews")
                .kpi("reports", "Reports about helpers", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REPORTS), Better.DOWN, REPORTS_LINK)
                .attention("serious", "Serious reports about helpers in this period",
                        sql.number(query, "SELECT COUNT(*)" + REPORTS + "AND p.severity IN ('HIGH', 'CRITICAL')"),
                        Severity.CRITICAL, REPORTS_LINK)
                .attention("unverified", "Active helpers waiting to be verified",
                        sql.number(query, "SELECT COUNT(*)" + HELPERS + "AND w.verification_status IN ('PENDING', 'UNDER_REVIEW')"),
                        Severity.WARNING, ADMIN_LINK)
                .chart("spread", "Ratings given", ChartType.BAR, Unit.COUNT, "Reviews",
                        sql.points(query, "SELECT CONCAT(x.stars, ' of 5'), COUNT(*) FROM (SELECT CAST(ROUND(r.rating, 0) AS INTEGER)"
                                + " AS stars" + REVIEWS + ") x GROUP BY x.stars ORDER BY x.stars"))
                .chart("report-reasons", "Reports by reason", ChartType.BAR, Unit.COUNT, "Reports",
                        sql.points(query, "SELECT p.category, COUNT(*)" + REPORTS + "GROUP BY p.category ORDER BY 2 DESC"))
                .table("workload", "Work of each helper",
                        List.of(Column.text("helper", "Helper"), new Column("booked", "Booked", Unit.COUNT),
                                new Column("completed", "Completed", Unit.COUNT),
                                new Column("cancelled", "Cancelled or refused", Unit.COUNT),
                                new Column("rating", "Average rating", Unit.RATING)),
                        sql.rows(query, "SELECT w.display_name AS helper, COUNT(b.id) AS booked,"
                                + " SUM(CASE WHEN b.status = 'COMPLETED' THEN 1 ELSE 0 END) AS completed,"
                                + " SUM(CASE WHEN b.status IN ('CANCELLED_BY_RESIDENT', 'CANCELLED_BY_WORKER', 'REJECTED')"
                                + " THEN 1 ELSE 0 END) AS cancelled,"
                                + " (SELECT ROUND(AVG(r.rating), 1) FROM manacommunity.home_service_reviews r"
                                + " WHERE r.reviewee_worker_id = w.id AND r.created_at >= :from AND r.created_at < :to) AS rating"
                                + " FROM manacommunity.home_service_workers w"
                                + " JOIN manacommunity.home_service_bookings b ON b.worker_id = w.id AND b.community_id = w.community_id"
                                + " WHERE w" + IN_COMMUNITY + "AND b.created_at >= :from AND b.created_at < :to"
                                + " GROUP BY w.id, w.display_name ORDER BY booked DESC, helper LIMIT 100"))
                .note("Completed and cancelled count the bookings made in this period.");
    }

    private void requests(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("requested", "Service requests raised", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REQUESTED), Better.NEITHER, REQUESTS_LINK)
                .kpi("jobs-done", "Service jobs completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + JOBS_DONE), Better.UP, REQUESTS_LINK)
                .kpi("open", "Service requests open now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + REQUESTS
                        + "AND s.status IN ('SUBMITTED', 'MATCHING', 'ASSIGNED', 'IN_PROGRESS')"), REQUESTS_LINK)
                .kpi("rating", "Average rating of service jobs", Unit.RATING,
                        sql.change(query, "SELECT AVG(CAST(r.rating AS NUMERIC(10, 2))) FROM manacommunity.sp_service_reviews r"
                                + " JOIN manacommunity.work_order o ON o.id = r.work_order_id WHERE o.community_id = :communityId"
                                + " AND r.created_at >= :from AND r.created_at < :to"), Better.UP, null)
                .kpi("instant", "Instant help booked", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + INSTANT), Better.UP, "/services/insta-help")
                .kpi("instant-done", "Instant help completed", Unit.PERCENT,
                        AnalyticsSql.percent(sql.change(query, "SELECT COUNT(*)" + INSTANT + "AND i.status = 'COMPLETED'"),
                                sql.change(query, "SELECT COUNT(*)" + INSTANT)), Better.UP, null)
                .attention("disputed", "Service requests in dispute",
                        sql.number(query, "SELECT COUNT(*)" + REQUESTS + "AND s.status = 'DISPUTED'"), Severity.CRITICAL, REQUESTS_LINK)
                .attention("unassigned", "Service requests without a provider for over a day",
                        sql.number(query, "SELECT COUNT(*)" + REQUESTS + "AND s.status IN ('SUBMITTED', 'MATCHING')"
                                + " AND s.created_at < LOCALTIMESTAMP - INTERVAL '1' DAY"), Severity.WARNING, REQUESTS_LINK)
                .chart("trend", "Service requests raised and jobs completed", ChartType.LINE, Unit.COUNT,
                        List.of("Raised", "Completed"),
                        sql.trend(query, byDay("s.created_at", "COUNT(*)", REQUESTED), byDay("o.actual_end", "COUNT(*)", JOBS_DONE)))
                .chart("categories", "Service requests by category", ChartType.BAR, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT c.name, COUNT(*) FROM manacommunity.service_request s"
                                + " LEFT JOIN manacommunity.service_category c ON c.id = s.category_id"
                                + " WHERE s.community_id = :communityId AND s.status <> 'DRAFT'"
                                + " AND s.created_at >= :from AND s.created_at < :to GROUP BY c.name ORDER BY 2 DESC LIMIT 10"))
                .chart("status", "Status of service requests raised", ChartType.DONUT, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT s.status, COUNT(*)" + REQUESTED + "GROUP BY s.status ORDER BY 2 DESC"))
                .chart("instant-kinds", "Instant help by service", ChartType.BAR, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT i.service_type, COUNT(*)" + INSTANT + "GROUP BY i.service_type ORDER BY 2 DESC"));
    }

    private void dailyHelp(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change marked = sql.change(query, "SELECT COUNT(*)" + ATTENDANCE
                + "AND t.status IN ('CHECKED_IN', 'CHECKED_OUT', 'ABSENT', 'ON_LEAVE')");
        report.kpi("staff", "Daily help registered", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + STAFF), DAILY_HELP_LINK)
                .kpi("households", "Homes with daily help", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(DISTINCT l.resident_user_id) FROM manacommunity.staff_household_link l"
                                + " WHERE l.community_id = :communityId AND l.active = TRUE"), DAILY_HELP_LINK)
                .kpi("visits", "Days worked", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + ATTENDANCE + PRESENT), Better.UP, DAILY_HELP_LINK)
                .kpi("present", "Present when marked", Unit.PERCENT,
                        AnalyticsSql.percent(sql.change(query, "SELECT COUNT(*)" + ATTENDANCE + PRESENT), marked), Better.UP, null)
                .kpi("inside", "Inside now", Unit.COUNT, sql.number(query, "SELECT COUNT(DISTINCT t.staff_id)"
                        + " FROM manacommunity.staff_attendance t JOIN manacommunity.domestic_staff d ON d.id = t.staff_id"
                        + " WHERE d.community_id = :communityId AND t.date = CURRENT_DATE AND t.status = 'CHECKED_IN'"), DAILY_HELP_LINK)
                .attention("police", "Daily help without a police check",
                        sql.number(query, "SELECT COUNT(*)" + STAFF + "AND d.police_verified = FALSE"), Severity.WARNING, DAILY_HELP_LINK)
                .chart("attendance", "Present and away", ChartType.LINE, Unit.COUNT, List.of("Present", "Absent or on leave"),
                        sql.trend(query, byDay("t.date", "COUNT(*)", ATTENDANCE + PRESENT),
                                byDay("t.date", "COUNT(*)", ATTENDANCE + AWAY)))
                .chart("roles", "Daily help by role", ChartType.BAR, Unit.COUNT, "People",
                        sql.points(query, "SELECT d.role, COUNT(*)" + STAFF + "GROUP BY d.role ORDER BY 2 DESC"))
                .table("by-role", "Attendance by role",
                        List.of(Column.text("role", "Role"), new Column("present", "Days worked", Unit.COUNT),
                                new Column("absent", "Days absent", Unit.COUNT), new Column("on_leave", "Days on leave", Unit.COUNT)),
                        sql.rows(query, "SELECT d.role AS role,"
                                + " SUM(CASE WHEN t.status IN ('CHECKED_IN', 'CHECKED_OUT') THEN 1 ELSE 0 END) AS present,"
                                + " SUM(CASE WHEN t.status = 'ABSENT' THEN 1 ELSE 0 END) AS absent,"
                                + " SUM(CASE WHEN t.status = 'ON_LEAVE' THEN 1 ELSE 0 END) AS on_leave" + ATTENDANCE
                                + "GROUP BY d.role ORDER BY present DESC"));
    }

    private void vehicleCare(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change booked = sql.change(query, "SELECT COUNT(*)" + VEHICLE);
        report.kpi("booked", "Bookings made", Unit.COUNT, booked, Better.UP, VEHICLE_LINK)
                .kpi("completed", "Completed so far", Unit.PERCENT,
                        AnalyticsSql.percent(sql.change(query, "SELECT COUNT(*)" + VEHICLE + "AND v.status = 'COMPLETED'"), booked),
                        Better.UP, VEHICLE_LINK)
                .kpi("value", "Value of bookings", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(v.total_amount), 0)" + VEHICLE_KEPT), Better.UP, VEHICLE_LINK)
                .kpi("rating", "Average rating", Unit.RATING,
                        sql.change(query, "SELECT AVG(CAST(v.rating AS NUMERIC(10, 2)))" + VEHICLE), Better.UP, null)
                .kpi("plans", "Active plans", Unit.COUNT, sql.number(query, "SELECT COUNT(*) FROM manacommunity.vehicle_care_plan n"
                        + " WHERE n.community_id = :communityId AND n.status = 'ACTIVE' AND n.end_date >= CURRENT_DATE"), VEHICLE_LINK)
                .attention("unassigned", "Confirmed bookings with nobody assigned",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.vehicle_care_booking v"
                                + " WHERE v.community_id = :communityId AND v.status = 'CONFIRMED' AND v.technician_id IS NULL"),
                        Severity.WARNING, VEHICLE_LINK)
                .chart("trend", "Bookings made", ChartType.LINE, Unit.COUNT, "Bookings",
                        sql.trend(query, byDay("v.created_at", "COUNT(*)", VEHICLE)))
                .chart("status", "Status of bookings made", ChartType.DONUT, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT v.status, COUNT(*)" + VEHICLE + "GROUP BY v.status ORDER BY 2 DESC"))
                .table("services", "By service",
                        List.of(Column.text("service", "Service"), new Column("bookings", "Bookings", Unit.COUNT),
                                new Column("amount", "Value", Unit.CURRENCY), new Column("rating", "Average rating", Unit.RATING)),
                        sql.rows(query, "SELECT g.name AS service, COUNT(*) AS bookings, SUM(v.total_amount) AS amount,"
                                + " ROUND(AVG(CAST(v.rating AS NUMERIC(10, 2))), 1) AS rating" + VEHICLE_KEPT
                                + "GROUP BY g.id, g.name ORDER BY bookings DESC, service LIMIT 50"))
                .note("Bookings still waiting for payment are left out.");
    }

    private void pets(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String registered = PETS + "AND p.created_at >= :from AND p.created_at < :to ";
        String given = " FROM manacommunity.pet_vaccination x WHERE x.community_id = :communityId"
                + " AND x.given_on >= :from AND x.given_on < :to ";
        report.kpi("pets", "Pets registered", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + PETS), PETS_LINK)
                .kpi("new", "Newly registered", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + registered), Better.NEITHER, PETS_LINK)
                .kpi("vaccinations", "Vaccinations recorded", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + given), Better.UP, PETS_LINK)
                .kpi("covered", "Pets with a vaccination in date", Unit.PERCENT,
                        AnalyticsSql.percent(sql.number(query, "SELECT COUNT(*)" + PETS + "AND p.vaccine_expiry_date >= CURRENT_DATE"),
                                sql.number(query, "SELECT COUNT(*)" + PETS)), PETS_LINK)
                .attention("expired", "Pets whose vaccination has run out",
                        sql.number(query, "SELECT COUNT(*)" + PETS + "AND p.vaccine_expiry_date < CURRENT_DATE"),
                        Severity.WARNING, PETS_LINK)
                .attention("due", "Vaccinations due in the next 30 days",
                        sql.number(query, "SELECT COUNT(*)" + PETS + "AND p.vaccine_expiry_date >= CURRENT_DATE"
                                + " AND p.vaccine_expiry_date < LOCALTIMESTAMP + INTERVAL '30' DAY"), Severity.INFO, PETS_LINK)
                .chart("species", "Pets by kind", ChartType.DONUT, Unit.COUNT, "Pets",
                        sql.points(query, "SELECT p.species, COUNT(*)" + PETS + "GROUP BY p.species ORDER BY 2 DESC"))
                .chart("trend", "Vaccinations recorded", ChartType.LINE, Unit.COUNT, "Vaccinations",
                        sql.trend(query, byDay("x.given_on", "COUNT(*)", given)));
    }

    private static String byDay(String time, String figure, String from) {
        return "SELECT CAST(" + time + " AS DATE), " + figure + from + "GROUP BY CAST(" + time + " AS DATE)";
    }
}
