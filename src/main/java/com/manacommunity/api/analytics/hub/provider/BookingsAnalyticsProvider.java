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

/** Amenity bookings: use, busy hours, cancellations and money, and the clubhouse with its point of sale. */
@Component
@RequiredArgsConstructor
public class BookingsAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "bookings", "Bookings", "Operations", "Amenity use, busy hours, cancellations, revenue and the clubhouse",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_BOOKINGS, ModuleConstants.MODULE_CLUBHOUSE_POS),
            List.of(PermissionConstants.VIEW_BOOKING_ANALYTICS, PermissionConstants.MANAGE_RESOURCES),
            List.of(
                    new Page("overview", "Overview", "Bookings made, coming up and waiting"),
                    new Page("amenities", "Amenities", "How much each amenity is used"),
                    new Page("busy-times", "Busy times", "The hours and days residents book"),
                    new Page("cancellations", "Cancellations", "Bookings cancelled, missed or never paid for"),
                    new Page("revenue", "Revenue", "Money collected and still due for bookings"),
                    new Page("clubhouse", "Clubhouse", "Point of sale and guest passes")));

    private static final String BOOKINGS = " FROM manacommunity.resource_booking b"
            + " JOIN manacommunity.resource a ON a.id = b.resource_id WHERE b.community_id = :communityId ";
    private static final String MADE = BOOKINGS + "AND b.created_at >= :from AND b.created_at < :to ";
    private static final String ON_DATE = BOOKINGS + "AND b.booking_date >= :from AND b.booking_date < :to ";
    /** Bookings that hold their slot: not waiting for approval, cancelled or rejected. */
    private static final String KEPT = "AND b.status IN ('CONFIRMED', 'CHECKED_IN', 'CHECKED_OUT') ";
    private static final String USED = ON_DATE + KEPT;
    /** A missed booking is stored as cancelled, with this reason and without a time of cancellation. */
    private static final String MISSED = ON_DATE + "AND b.status = 'CANCELLED' AND b.cancellation_reason = 'NO_SHOW' ";
    private static final String CANCELLED = BOOKINGS + "AND b.status = 'CANCELLED'"
            + " AND COALESCE(b.cancellation_reason, '') NOT IN ('NO_SHOW', 'PAYMENT_HOLD_EXPIRED')"
            + " AND b.cancelled_at >= :from AND b.cancelled_at < :to ";
    private static final String UNPAID_EXPIRED = BOOKINGS + "AND b.status = 'CANCELLED'"
            + " AND b.cancellation_reason = 'PAYMENT_HOLD_EXPIRED' AND b.cancelled_at >= :from AND b.cancelled_at < :to ";
    private static final String PAID = MADE + "AND b.payment_status = 'PAID' ";
    private static final String PAYMENT_DUE =
            BOOKINGS + "AND b.status IN ('PENDING', 'CONFIRMED', 'CHECKED_IN', 'CHECKED_OUT')"
                    + " AND b.payment_status IN ('PENDING', 'INITIATED') AND b.total_amount > 0 ";
    /** Hours of a booking within one day; empty for bookings of whole days or past midnight. */
    private static final String HOURS = "CASE WHEN b.end_time > b.start_time"
            + " AND COALESCE(b.end_date, b.booking_date) = b.booking_date"
            + " THEN EXTRACT(EPOCH FROM (b.end_time - b.start_time)) / 3600.0 END";
    private static final String START_HOUR = "EXTRACT(HOUR FROM b.start_time)";

    private static final String SALES = " FROM clubhouse.pos_orders o WHERE o.society_id = :communityId"
            + " AND o.status = 'CAPTURED' AND o.ordered_at >= :from AND o.ordered_at < :to ";
    private static final String GUEST_PASSES = " FROM clubhouse.guest_access_passes p WHERE p.society_id = :communityId"
            + " AND p.status <> 'CANCELLED' AND p.visit_date >= :from AND p.visit_date < :to ";

    private static final String LINK = "/bookings";
    private static final String CLUBHOUSE_LINK = "/clubhouse";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "amenities" -> amenities(query, report);
            case "busy-times" -> busyTimes(query, report);
            case "cancellations" -> cancellations(query, report);
            case "revenue" -> revenue(query, report);
            case "clubhouse" -> clubhouse(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("made", "Bookings made", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + MADE), Better.UP, LINK)
                .kpi("residents", "Residents who booked", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT b.booked_by)" + MADE), Better.UP, LINK)
                .kpi("upcoming", "Confirmed and coming up", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + BOOKINGS
                        + "AND b.status = 'CONFIRMED' AND b.booking_date >= CURRENT_DATE"), LINK)
                .kpi("waitlist", "Waiting for a slot now", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.booking_waitlist w"
                                + " WHERE w.community_id = :communityId AND w.status = 'WAITING' AND w.resource_id IS NOT NULL"
                                + " AND w.requested_date >= CURRENT_DATE"), LINK)
                .kpi("rating", "Average rating", Unit.RATING,
                        sql.change(query, "SELECT AVG(CAST(b.rating AS NUMERIC(10, 2)))" + BOOKINGS
                                + "AND b.rating IS NOT NULL AND b.rated_at >= :from AND b.rated_at < :to"), Better.UP, null)
                .attention("approval", "Bookings waiting for approval",
                        sql.number(query, "SELECT COUNT(*)" + BOOKINGS + "AND b.status = 'PENDING'"
                                + " AND b.approval_status = 'PENDING' AND b.booking_date >= CURRENT_DATE"), Severity.WARNING, LINK)
                .attention("closed", "Amenities closed for maintenance now",
                        sql.number(query, "SELECT COUNT(DISTINCT m.resource_id) FROM manacommunity.resource_maintenance m"
                                + " WHERE m.community_id = :communityId AND m.status IN ('PLANNED', 'IN_PROGRESS')"
                                + " AND m.start_date <= LOCALTIMESTAMP AND m.end_date > LOCALTIMESTAMP"), Severity.INFO, LINK)
                .chart("trend", "Bookings made and cancelled", ChartType.LINE, Unit.COUNT, List.of("Made", "Cancelled"),
                        sql.trend(query, byDay("b.created_at", "COUNT(*)", MADE), byDay("b.cancelled_at", "COUNT(*)", CANCELLED)))
                .chart("outcome", "What became of bookings made", ChartType.DONUT, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT x.outcome, COUNT(*) FROM (SELECT CASE"
                                + " WHEN b.status = 'CANCELLED' AND b.cancellation_reason = 'NO_SHOW' THEN 'Missed'"
                                + " WHEN b.status = 'CANCELLED' AND b.cancellation_reason = 'PAYMENT_HOLD_EXPIRED' THEN 'Not paid in time'"
                                + " ELSE CAST(b.status AS VARCHAR) END AS outcome" + MADE + ") x GROUP BY x.outcome ORDER BY 2 DESC"))
                .chart("categories", "Bookings made by category", ChartType.BAR, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT c.name, COUNT(*) FROM manacommunity.resource_booking b"
                                + " JOIN manacommunity.resource a ON a.id = b.resource_id"
                                + " LEFT JOIN manacommunity.resource_category c ON c.id = a.category_id"
                                + " WHERE b.community_id = :communityId AND b.created_at >= :from AND b.created_at < :to"
                                + " GROUP BY c.name ORDER BY 2 DESC LIMIT 10"));
    }

    private void amenities(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String open = " FROM manacommunity.resource a WHERE a.community_id = :communityId"
                + " AND a.deleted = FALSE AND a.status = 'ACTIVE' ";
        report.kpi("open", "Amenities open for booking", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + open), LINK)
                .kpi("booked", "Amenities booked", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT b.resource_id)" + USED), Better.UP, LINK)
                .kpi("bookings", "Bookings in this period", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + USED), Better.UP, LINK)
                .kpi("hours", "Hours booked", Unit.HOURS,
                        sql.change(query, "SELECT COALESCE(SUM(" + HOURS + "), 0)" + USED), Better.UP, LINK)
                .kpi("unused", "Open amenities nobody booked", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + open + "AND NOT EXISTS (SELECT 1"
                                + " FROM manacommunity.resource_booking b WHERE b.resource_id = a.id"
                                + " AND b.booking_date >= :from AND b.booking_date < :to " + KEPT + ")"), LINK)
                .chart("by-amenity", "Bookings by amenity", ChartType.BAR, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT a.name, COUNT(*)" + USED + "GROUP BY a.id, a.name ORDER BY 2 DESC LIMIT 10"))
                .chart("trend", "Bookings by date of use", ChartType.LINE, Unit.COUNT, "Bookings",
                        sql.trend(query, byDay("b.booking_date", "COUNT(*)", USED)))
                .table("detail", "Use of each amenity",
                        List.of(Column.text("amenity", "Amenity"), new Column("bookings", "Bookings", Unit.COUNT),
                                new Column("hours", "Hours booked", Unit.HOURS), new Column("guests", "Guests", Unit.COUNT),
                                new Column("missed", "Missed", Unit.COUNT), new Column("rating", "Average rating", Unit.RATING)),
                        sql.rows(query, "SELECT a.name AS amenity,"
                                + " SUM(CASE WHEN b.status <> 'CANCELLED' THEN 1 ELSE 0 END) AS bookings,"
                                + " ROUND(SUM(CASE WHEN b.status <> 'CANCELLED' THEN " + HOURS + " END), 1) AS hours,"
                                + " SUM(CASE WHEN b.status <> 'CANCELLED' THEN COALESCE(b.number_of_guests, 0) ELSE 0 END) AS guests,"
                                + " SUM(CASE WHEN b.status = 'CANCELLED' THEN 1 ELSE 0 END) AS missed,"
                                + " ROUND(AVG(CAST(b.rating AS NUMERIC(10, 2))), 1) AS rating" + ON_DATE
                                + "AND (b.status IN ('CONFIRMED', 'CHECKED_IN', 'CHECKED_OUT')"
                                + " OR (b.status = 'CANCELLED' AND b.cancellation_reason = 'NO_SHOW'))"
                                + " GROUP BY a.id, a.name ORDER BY bookings DESC, amenity LIMIT 100"))
                .note("Hours leave out bookings of whole days and those that end after midnight.");
    }

    private void busyTimes(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change all = sql.change(query, "SELECT COUNT(*)" + USED);
        String evening = USED + "AND " + START_HOUR + " >= 17 ";
        String weekend = USED + "AND EXTRACT(ISODOW FROM b.booking_date) >= 6 ";
        report.kpi("bookings", "Bookings in this period", Unit.COUNT, all, Better.UP, LINK)
                .kpi("evening", "Starting at 5 pm or later", Unit.PERCENT,
                        AnalyticsSql.percent(sql.change(query, "SELECT COUNT(*)" + evening), all), Better.NEITHER, null)
                .kpi("weekend", "On Saturday or Sunday", Unit.PERCENT,
                        AnalyticsSql.percent(sql.change(query, "SELECT COUNT(*)" + weekend), all), Better.NEITHER, null)
                .chart("hours", "Bookings by starting hour", ChartType.BAR, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT CONCAT(CASE WHEN x.starts < 10 THEN '0' ELSE '' END, x.starts, ':00'), COUNT(*)"
                                + " FROM (SELECT CAST(" + START_HOUR + " AS INTEGER) AS starts" + USED + ") x"
                                + " GROUP BY x.starts ORDER BY x.starts"))
                .chart("weekdays", "Bookings by day of the week", ChartType.BAR, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT CASE x.weekday WHEN 1 THEN 'Monday' WHEN 2 THEN 'Tuesday'"
                                + " WHEN 3 THEN 'Wednesday' WHEN 4 THEN 'Thursday' WHEN 5 THEN 'Friday'"
                                + " WHEN 6 THEN 'Saturday' ELSE 'Sunday' END, COUNT(*)"
                                + " FROM (SELECT CAST(EXTRACT(ISODOW FROM b.booking_date) AS INTEGER) AS weekday" + USED + ") x"
                                + " GROUP BY x.weekday ORDER BY x.weekday"))
                .table("busiest", "Busiest slots",
                        List.of(Column.text("amenity", "Amenity"), Column.text("starts", "Starts"),
                                new Column("bookings", "Bookings", Unit.COUNT)),
                        sql.rows(query, "SELECT a.name AS amenity, b.start_time AS starts, COUNT(*) AS bookings" + USED
                                + "GROUP BY a.id, a.name, b.start_time ORDER BY bookings DESC, starts LIMIT 25"))
                .note("Hours and days without a booking are not drawn.");
    }

    private void cancellations(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change missed = sql.change(query, "SELECT COUNT(*)" + MISSED);
        AnalyticsSql.Change due = sql.change(query, "SELECT COUNT(*)" + ON_DATE + "AND b.booking_date <= CURRENT_DATE"
                + " AND (b.status IN ('CONFIRMED', 'CHECKED_IN', 'CHECKED_OUT')"
                + " OR (b.status = 'CANCELLED' AND b.cancellation_reason = 'NO_SHOW'))");
        report.kpi("cancelled", "Bookings cancelled", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + CANCELLED), Better.DOWN, LINK)
                .kpi("missed", "Missed bookings", Unit.COUNT, missed, Better.DOWN, LINK)
                .kpi("missed-share", "Share of bookings missed", Unit.PERCENT, AnalyticsSql.percent(missed, due), Better.DOWN, null)
                .kpi("unpaid", "Released because nobody paid", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + UNPAID_EXPIRED), Better.DOWN, LINK)
                .kpi("rejected", "Requests rejected", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + MADE + "AND b.status = 'REJECTED'"), Better.DOWN, LINK)
                .kpi("fees", "Cancellation fees", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(b.cancellation_fee), 0)" + CANCELLED), Better.NEITHER, LINK)
                .chart("trend", "Cancelled and missed", ChartType.LINE, Unit.COUNT, List.of("Cancelled", "Missed"),
                        sql.trend(query, byDay("b.cancelled_at", "COUNT(*)", CANCELLED), byDay("b.booking_date", "COUNT(*)", MISSED)))
                .chart("notice", "Notice given", ChartType.BAR, Unit.COUNT, "Cancellations",
                        sql.points(query, "SELECT x.notice, COUNT(*) FROM (SELECT b.booking_date, CASE"
                                + " WHEN b.cancelled_at >= b.booking_date THEN 'Same day'"
                                + " WHEN b.cancelled_at >= b.booking_date - INTERVAL '1' DAY THEN 'The day before'"
                                + " WHEN b.cancelled_at >= b.booking_date - INTERVAL '7' DAY THEN '2–7 days before'"
                                + " ELSE 'Over a week before' END AS notice, CASE"
                                + " WHEN b.cancelled_at >= b.booking_date THEN 1"
                                + " WHEN b.cancelled_at >= b.booking_date - INTERVAL '1' DAY THEN 2"
                                + " WHEN b.cancelled_at >= b.booking_date - INTERVAL '7' DAY THEN 3 ELSE 4 END AS place"
                                + CANCELLED + ") x GROUP BY x.notice, x.place ORDER BY x.place"))
                .chart("cancelled-by", "Who cancelled", ChartType.DONUT, Unit.COUNT, "Cancellations",
                        sql.points(query, "SELECT x.who, COUNT(*) FROM (SELECT CASE WHEN b.cancelled_by_resident = TRUE"
                                + " THEN 'Resident' ELSE 'Management' END AS who" + CANCELLED + ") x GROUP BY x.who ORDER BY 2 DESC"))
                .table("by-amenity", "Cancelled and missed by amenity",
                        List.of(Column.text("amenity", "Amenity"), new Column("cancelled", "Cancelled", Unit.COUNT),
                                new Column("missed", "Missed", Unit.COUNT)),
                        sql.rows(query, "SELECT x.amenity AS amenity, SUM(x.cancelled) AS cancelled, SUM(x.missed) AS missed FROM ("
                                + "SELECT a.id AS amenity_id, a.name AS amenity, 1 AS cancelled, 0 AS missed" + CANCELLED
                                + "UNION ALL SELECT a.id, a.name, 0, 1" + MISSED
                                + ") x GROUP BY x.amenity_id, x.amenity ORDER BY SUM(x.cancelled) + SUM(x.missed) DESC LIMIT 50"));
    }

    private void revenue(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("collected", "Collected for bookings made", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(b.total_amount), 0)" + PAID), Better.UP, LINK)
                .kpi("paid", "Paid bookings", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + PAID + "AND b.total_amount > 0"), Better.UP, LINK)
                .kpi("average", "Average paid booking", Unit.CURRENCY,
                        sql.change(query, "SELECT AVG(b.total_amount)" + PAID + "AND b.total_amount > 0"), Better.NEITHER, null)
                .kpi("due", "Still to be paid", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(b.total_amount), 0)" + PAYMENT_DUE), LINK)
                .attention("refunds", "Bookings waiting for a refund",
                        sql.number(query, "SELECT COUNT(*)" + BOOKINGS + "AND b.payment_status = 'REFUND_PENDING'"),
                        Severity.WARNING, LINK)
                .attention("used-unpaid", "Past bookings not paid for",
                        sql.number(query, "SELECT COUNT(*)" + PAYMENT_DUE + KEPT + "AND b.booking_date < CURRENT_DATE"),
                        Severity.CRITICAL, LINK)
                .chart("trend", "Collected by booking day", ChartType.LINE, Unit.CURRENCY, "Collected",
                        sql.trend(query, byDay("b.created_at", "SUM(b.total_amount)", PAID)))
                .chart("payment-status", "Payment status of bookings made", ChartType.DONUT, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT b.payment_status, COUNT(*)" + MADE + "AND b.total_amount > 0"
                                + " GROUP BY b.payment_status ORDER BY 2 DESC"))
                .table("by-amenity", "Money by amenity",
                        List.of(Column.text("amenity", "Amenity"), new Column("paid", "Paid bookings", Unit.COUNT),
                                new Column("collected", "Collected", Unit.CURRENCY)),
                        sql.rows(query, "SELECT a.name AS amenity, COUNT(*) AS paid, SUM(b.total_amount) AS collected" + PAID
                                + "AND b.total_amount > 0 GROUP BY a.id, a.name ORDER BY collected DESC LIMIT 100"))
                .note("Amounts include tax and leave out deposits. They count on the day the booking was made.");
    }

    private void clubhouse(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String rupees = "COALESCE(SUM(o.total_paise), 0) / 100.0";
        AnalyticsSql.Change passes = sql.change(query, "SELECT COUNT(*)" + GUEST_PASSES);
        report.kpi("sales", "Point of sale", Unit.CURRENCY, sql.change(query, "SELECT " + rupees + SALES), Better.UP, CLUBHOUSE_LINK)
                .kpi("orders", "Orders", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + SALES), Better.UP, CLUBHOUSE_LINK)
                .kpi("average", "Average order", Unit.CURRENCY,
                        sql.change(query, "SELECT AVG(o.total_paise / 100.0)" + SALES), Better.UP, null)
                .kpi("guest-passes", "Guest passes", Unit.COUNT, passes, Better.UP, CLUBHOUSE_LINK)
                .kpi("guest-charges", "Guest pass charges", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.total_paise), 0) / 100.0" + GUEST_PASSES), Better.UP, CLUBHOUSE_LINK)
                .kpi("guest-used", "Guest passes used", Unit.PERCENT,
                        AnalyticsSql.percent(sql.change(query, "SELECT COUNT(*)" + GUEST_PASSES + "AND p.entry_count > 0"), passes),
                        Better.UP, null)
                .attention("review", "Point of sale orders held for review",
                        sql.number(query, "SELECT COUNT(*) FROM clubhouse.pos_orders o"
                                + " WHERE o.society_id = :communityId AND o.status = 'HELD_FOR_REVIEW'"), Severity.WARNING, CLUBHOUSE_LINK)
                .chart("trend", "Point of sale over time", ChartType.LINE, Unit.CURRENCY, "Sales",
                        sql.trend(query, byDay("o.ordered_at", "SUM(o.total_paise) / 100.0", SALES)))
                .chart("outlets", "Sales by outlet", ChartType.BAR, Unit.CURRENCY, "Sales",
                        sql.points(query, "SELECT o.outlet_name, SUM(o.total_paise) / 100.0" + SALES
                                + "GROUP BY o.outlet_name ORDER BY 2 DESC LIMIT 10"))
                .chart("settlement", "How orders were settled", ChartType.DONUT, Unit.COUNT, "Orders",
                        sql.points(query, "SELECT o.settlement_mode, COUNT(*)" + SALES + "GROUP BY o.settlement_mode ORDER BY 2 DESC"))
                .chart("guest-facilities", "Guest passes by facility", ChartType.BAR, Unit.COUNT, "Passes",
                        sql.points(query, "SELECT p.facility_code, COUNT(*)" + GUEST_PASSES
                                + "GROUP BY p.facility_code ORDER BY 2 DESC LIMIT 10"))
                .note("Amounts include GST. Orders held for review or voided are not counted as sales.");
    }

    private static String byDay(String time, String figure, String from) {
        return "SELECT CAST(" + time + " AS DATE), " + figure + from + "GROUP BY CAST(" + time + " AS DATE)";
    }
}
