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

/** Getting around: commuting together, carpools, booked rides, the school bus and community trips. Totals only. */
@Component
@RequiredArgsConstructor
public class MobilityAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "mobility", "Travel", "Mobility", "Shared commutes, carpools, rides, school bus and trips",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_TRIPS),
            // No permission of its own exists for travel, so this stays with those who manage the society.
            List.of(PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("commute", "Commute", "Rides neighbours offer each other to work"),
                    new Page("carpool", "Carpools", "Planned shared journeys and requests matched"),
                    new Page("rides", "Booked rides", "Rides requested from drivers, and waiting times"),
                    new Page("school-bus", "School bus", "Journeys and boarding, as totals"),
                    new Page("trips", "Community trips", "Bookings and seats filled")));

    private static final String RIDES = " FROM manacommunity.commute_ride r WHERE r.community_id = :communityId AND r.is_deleted = FALSE ";
    private static final String DEPARTING = RIDES + "AND r.ride_type = 'OFFER' AND r.departure_time >= :from AND r.departure_time < :to ";
    private static final String RUNNING = DEPARTING + "AND r.status <> 'CANCELLED' ";
    private static final String POSTED = RIDES + "AND r.created_at >= :from AND r.created_at < :to ";
    private static final String RIDE_BOOKINGS = " FROM manacommunity.commute_booking b JOIN manacommunity.commute_ride r ON r.id = b.ride_id"
            + " WHERE r.community_id = :communityId AND b.created_at >= :from AND b.created_at < :to ";
    private static final String OFFERS = " FROM manacommunity.mobility_carpool_offer o WHERE o.community_id = :communityId"
            + " AND o.departure_time >= :from AND o.departure_time < :to ";
    private static final String OFFERS_RUNNING = OFFERS + "AND o.status <> 'CANCELLED' ";
    private static final String REQUESTS = " FROM manacommunity.mobility_airport_ride_request q WHERE q.community_id = :communityId"
            + " AND q.created_at >= :from AND q.created_at < :to ";
    private static final String TAXI = " FROM manacommunity.mobility_trip t WHERE t.community_id = :communityId"
            + " AND t.requested_at >= :from AND t.requested_at < :to ";
    private static final String WAIT = "EXTRACT(EPOCH FROM (t.picked_up_at - t.requested_at)) / 60.0";
    private static final String CHILD_JOURNEYS = " FROM manacommunity.school_bus_trip_log l JOIN manacommunity.school_bus b ON b.id = l.bus_id"
            + " WHERE b.community_id = :communityId AND l.trip_date >= :from AND l.trip_date < :to ";
    private static final String BUS_RUNS = " FROM (SELECT DISTINCT l.bus_id, l.trip_date, l.direction" + CHILD_JOURNEYS + ") n ";
    private static final String BOARDED = "l.child_picked_up = TRUE";
    private static final String ABSENT = "l.child_picked_up = FALSE AND l.notes = 'ABSENT'";
    private static final String TRIP_BOOKINGS = " FROM manacommunity.community_trip_booking b"
            + " JOIN manacommunity.community_trip t ON t.id = b.trip_id WHERE t.community_id = :communityId"
            + " AND b.booked_at >= :from AND b.booked_at < :to ";
    private static final String COMMUTE_LINK = "/commute";
    private static final String CARPOOL_LINK = "/mobility/carpool";
    private static final String RIDES_LINK = "/mobility";
    private static final String BUS_LINK = "/school-bus";
    private static final String TRIPS_LINK = "/trips";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "commute" -> commute(query, report);
            case "carpool" -> carpool(query, report);
            case "rides" -> rides(query, report);
            case "school-bus" -> schoolBus(query, report);
            case "trips" -> trips(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void commute(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change seats = sql.change(query, "SELECT COALESCE(SUM(r.total_seats), 0)" + RUNNING);
        AnalyticsSql.Change taken = sql.change(query, "SELECT COALESCE(SUM(r.total_seats - r.available_seats), 0)" + RUNNING);
        report.kpi("rides", "Rides offered", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + DEPARTING), Better.UP, COMMUTE_LINK)
                .kpi("taken", "Seats taken", Unit.COUNT, taken, Better.UP, COMMUTE_LINK)
                .kpi("filled", "Seats filled", Unit.PERCENT, AnalyticsSql.percent(taken, seats), Better.UP, null)
                .kpi("drivers", "People offering rides", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT r.driver_id)" + DEPARTING), Better.UP, null)
                .kpi("cancelled", "Rides cancelled", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + DEPARTING + "AND r.status = 'CANCELLED'"), Better.DOWN, COMMUTE_LINK)
                .kpi("rating", "Average rating", Unit.RATING,
                        sql.change(query, "SELECT AVG(CAST(g.score AS NUMERIC(10, 2))) FROM manacommunity.commute_rating g"
                                + " JOIN manacommunity.commute_ride r ON r.id = g.ride_id WHERE r.community_id = :communityId"
                                + " AND g.created_at >= :from AND g.created_at < :to"), Better.UP, null)
                .chart("trend", "Rides posted", ChartType.LINE, Unit.COUNT, List.of("Offered", "Wanted"),
                        sql.trend(query,
                                "SELECT CAST(r.created_at AS DATE), COUNT(*)" + POSTED + "AND r.ride_type = 'OFFER' GROUP BY CAST(r.created_at AS DATE)",
                                "SELECT CAST(r.created_at AS DATE), COUNT(*)" + POSTED
                                        + "AND r.ride_type = 'REQUEST' GROUP BY CAST(r.created_at AS DATE)"))
                .chart("bookings", "Seat requests by result", ChartType.DONUT, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT b.status, COUNT(*)" + RIDE_BOOKINGS + "GROUP BY b.status ORDER BY 2 DESC"))
                .chart("hours", "When rides leave", ChartType.BAR, Unit.COUNT, "Rides",
                        HourOfDay.points(sql, query, "SELECT EXTRACT(HOUR FROM r.departure_time), COUNT(*)" + RUNNING
                                + "GROUP BY EXTRACT(HOUR FROM r.departure_time)"));
    }

    private void carpool(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change seats = sql.change(query, "SELECT COALESCE(SUM(o.total_seats), 0)" + OFFERS_RUNNING);
        AnalyticsSql.Change taken = sql.change(query, "SELECT COALESCE(SUM(o.total_seats - o.available_seats), 0)" + OFFERS_RUNNING);
        AnalyticsSql.Change requests = sql.change(query, "SELECT COUNT(*)" + REQUESTS);
        AnalyticsSql.Change matched = sql.change(query, "SELECT COUNT(*)" + REQUESTS + "AND q.status = 'MATCHED'");
        report.kpi("offers", "Carpools offered", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + OFFERS), Better.UP, CARPOOL_LINK)
                .kpi("taken", "Seats taken", Unit.COUNT, taken, Better.UP, CARPOOL_LINK)
                .kpi("filled", "Seats filled", Unit.PERCENT, AnalyticsSql.percent(taken, seats), Better.UP, null)
                .kpi("requests", "Journeys asked for", Unit.COUNT, requests, Better.UP, CARPOOL_LINK)
                .kpi("matched", "Requests matched", Unit.PERCENT, AnalyticsSql.percent(matched, requests), Better.UP, null)
                .chart("trend", "Carpools by departure date", ChartType.LINE, Unit.COUNT, "Carpools",
                        sql.trend(query, "SELECT CAST(o.departure_time AS DATE), COUNT(*)" + OFFERS + "GROUP BY CAST(o.departure_time AS DATE)"))
                .chart("journeys", "Carpools by kind of journey", ChartType.BAR, Unit.COUNT, "Carpools",
                        sql.points(query, "SELECT o.journey_type, COUNT(*)" + OFFERS + "GROUP BY o.journey_type ORDER BY 2 DESC"))
                .chart("request-status", "Requests by result", ChartType.DONUT, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT q.status, COUNT(*)" + REQUESTS + "GROUP BY q.status ORDER BY 2 DESC"));
    }

    private void rides(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change requested = sql.change(query, "SELECT COUNT(*)" + TAXI);
        AnalyticsSql.Change completed = sql.change(query, "SELECT COUNT(*)" + TAXI + "AND t.status = 'COMPLETED'");
        report.kpi("requested", "Rides requested", Unit.COUNT, requested, Better.UP, RIDES_LINK)
                .kpi("completed", "Rides completed", Unit.PERCENT, AnalyticsSql.percent(completed, requested), Better.UP, RIDES_LINK)
                .kpi("no-driver", "No driver found", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + TAXI + "AND t.status = 'NO_DRIVER_FOUND'"), Better.DOWN, RIDES_LINK)
                .kpi("wait", "Average wait for pick-up", Unit.MINUTES, sql.change(query, "SELECT AVG(" + WAIT + ")" + TAXI), Better.DOWN, null)
                .kpi("fares", "Fares of completed rides", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(t.final_fare), 0)" + TAXI + "AND t.status = 'COMPLETED'"), Better.NEITHER, null)
                .kpi("rating", "Average rating", Unit.RATING,
                        sql.change(query, "SELECT AVG(CAST(t.passenger_rating AS NUMERIC(10, 2)))" + TAXI), Better.UP, null)
                .chart("trend", "Rides requested and completed", ChartType.LINE, Unit.COUNT, List.of("Requested", "Completed"),
                        sql.trend(query,
                                "SELECT CAST(t.requested_at AS DATE), COUNT(*)" + TAXI + "GROUP BY CAST(t.requested_at AS DATE)",
                                "SELECT CAST(t.requested_at AS DATE), COUNT(*)" + TAXI
                                        + "AND t.status = 'COMPLETED' GROUP BY CAST(t.requested_at AS DATE)"))
                .chart("status", "Rides by result", ChartType.DONUT, Unit.COUNT, "Rides",
                        sql.points(query, "SELECT t.status, COUNT(*)" + TAXI + "GROUP BY t.status ORDER BY 2 DESC"))
                .table("types", "Rides by kind",
                        List.of(Column.text("kind", "Kind"), new Column("requested", "Requested", Unit.COUNT),
                                new Column("completed", "Completed", Unit.COUNT), new Column("wait", "Average wait", Unit.MINUTES)),
                        sql.rows(query, "SELECT CAST(t.service_type AS VARCHAR(40)) AS kind, COUNT(*) AS requested,"
                                + " SUM(CASE WHEN t.status = 'COMPLETED' THEN 1 ELSE 0 END) AS completed,"
                                + " ROUND(AVG(" + WAIT + "), 1) AS wait" + TAXI + "GROUP BY t.service_type ORDER BY requested DESC"));
    }

    private void schoolBus(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change expected = sql.change(query, "SELECT COUNT(*)" + CHILD_JOURNEYS);
        AnalyticsSql.Change boarded = sql.change(query, "SELECT COUNT(*)" + CHILD_JOURNEYS + "AND " + BOARDED);
        report.kpi("buses", "Buses", Unit.COUNT, sql.number(query, "SELECT COUNT(*) FROM manacommunity.school_bus b"
                        + " WHERE b.community_id = :communityId"), BUS_LINK)
                .kpi("runs", "Bus runs", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + BUS_RUNS), Better.NEITHER, BUS_LINK)
                .kpi("expected", "Child journeys expected", Unit.COUNT, expected, Better.NEITHER, BUS_LINK)
                .kpi("boarded", "Boarded", Unit.PERCENT, AnalyticsSql.percent(boarded, expected), Better.UP, BUS_LINK)
                .kpi("absent", "Marked absent", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + CHILD_JOURNEYS + "AND " + ABSENT), Better.NEITHER, BUS_LINK)
                .attention("no-drop", "Journeys on earlier days with boarding but no drop-off marked",
                        sql.number(query, "SELECT COUNT(*)" + CHILD_JOURNEYS + "AND " + BOARDED
                                + " AND l.dropped_off_at IS NULL AND l.trip_date < CURRENT_DATE"), Severity.CRITICAL, BUS_LINK)
                .attention("not-marked", "Journeys on earlier days marked neither boarded nor absent",
                        sql.number(query, "SELECT COUNT(*)" + CHILD_JOURNEYS + "AND l.child_picked_up = FALSE"
                                + " AND (l.notes IS NULL OR l.notes <> 'ABSENT') AND l.trip_date < CURRENT_DATE"), Severity.WARNING, BUS_LINK)
                .chart("trend", "Child journeys expected and boarded", ChartType.LINE, Unit.COUNT, List.of("Expected", "Boarded"),
                        sql.trend(query,
                                "SELECT l.trip_date, COUNT(*)" + CHILD_JOURNEYS + "GROUP BY l.trip_date",
                                "SELECT l.trip_date, COUNT(*)" + CHILD_JOURNEYS + "AND " + BOARDED + " GROUP BY l.trip_date"))
                .chart("directions", "Journeys by direction", ChartType.BAR, Unit.COUNT, List.of("Expected", "Boarded"),
                        sql.points(query, "SELECT l.direction, COUNT(*), SUM(CASE WHEN " + BOARDED + " THEN 1 ELSE 0 END)"
                                + CHILD_JOURNEYS + "GROUP BY l.direction ORDER BY 2 DESC"))
                .note("Totals only. Children, stops and routes are not shown here.");
    }

    private void trips(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String kept = TRIP_BOOKINGS + "AND b.status <> 'CANCELLED' ";
        report.kpi("bookings", "Bookings", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + TRIP_BOOKINGS), Better.UP, TRIPS_LINK)
                .kpi("travellers", "People booked", Unit.COUNT,
                        sql.change(query, "SELECT COALESCE(SUM(b.participant_count), 0)" + kept), Better.UP, TRIPS_LINK)
                .kpi("cancelled", "Bookings cancelled", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + TRIP_BOOKINGS + "AND b.status = 'CANCELLED'"), Better.DOWN, TRIPS_LINK)
                .kpi("value", "Value of bookings kept", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(b.total_amount), 0)" + kept), Better.UP, null)
                .chart("trend", "Bookings made", ChartType.LINE, Unit.COUNT, "Bookings",
                        sql.trend(query, "SELECT CAST(b.booked_at AS DATE), COUNT(*)" + TRIP_BOOKINGS + "GROUP BY CAST(b.booked_at AS DATE)"))
                .chart("categories", "People booked by kind of trip", ChartType.BAR, Unit.COUNT, "People",
                        sql.points(query, "SELECT t.category, SUM(b.participant_count)" + kept + "GROUP BY t.category ORDER BY 2 DESC LIMIT 10"))
                .table("upcoming", "Trips open for booking",
                        List.of(Column.text("trip", "Trip"), Column.text("departs", "Departs"), new Column("seats", "Seats", Unit.COUNT),
                                new Column("booked", "Booked", Unit.COUNT)),
                        sql.rows(query, "SELECT t.title AS trip, t.departure_date AS departs, t.total_seats AS seats, t.booked_seats AS booked"
                                + " FROM manacommunity.community_trip t WHERE t.community_id = :communityId AND t.status = 'UPCOMING'"
                                + " ORDER BY t.created_at DESC LIMIT 50"))
                .note("The value is what was booked, not what has been paid. Trips saved without a society are not counted.");
    }
}
