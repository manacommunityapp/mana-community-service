package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import static com.manacommunity.api.analytics.hub.provider.TestRows.insert;
import static org.assertj.core.api.Assertions.assertThat;

class MobilityAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private static final OffsetDateTime NOW_HERE = OffsetDateTime.now();

    private int next;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new MobilityAnalyticsProvider(sql);
    }

    @BeforeEach
    void records() {
        ignoreForeignKeys();
        ride(1L, COMMUNITY, "COMPLETED", 4, 1, false);
        ride(2L, COMMUNITY, "CANCELLED", 4, 4, false);
        ride(3L, COMMUNITY, "ACTIVE", 4, 0, true);
        ride(4L, OTHER_COMMUNITY, "ACTIVE", 4, 0, false);
        seat(1L, "CONFIRMED");
        seat(4L, "CONFIRMED");
        rating(1L, 4);
        rating(4L, 1);

        offer(COMMUNITY, 3, 1);
        offer(OTHER_COMMUNITY, 3, 0);
        request(COMMUNITY, "MATCHED");
        request(COMMUNITY, "OPEN");
        request(OTHER_COMMUNITY, "OPEN");

        taxi(COMMUNITY, "COMPLETED", 8, 150);
        taxi(COMMUNITY, "NO_DRIVER_FOUND", null, null);
        taxi(OTHER_COMMUNITY, "COMPLETED", 60, 900);

        bus(1L, COMMUNITY);
        bus(2L, OTHER_COMMUNITY);
        child(1L, 1L, TODAY.minusDays(1), true, "16:00", null);
        child(1L, 2L, TODAY.minusDays(1), true, null, null);
        child(1L, 3L, TODAY.minusDays(1), false, null, "ABSENT");
        child(1L, 4L, TODAY.minusDays(1), false, null, null);
        child(2L, 5L, TODAY.minusDays(1), true, null, null);

        trip("T1", COMMUNITY);
        trip("T2", OTHER_COMMUNITY);
        tripBooking("T1", "CONFIRMED", 2, 1000);
        tripBooking("T1", "CANCELLED", 3, 1500);
        tripBooking("T2", "CONFIRMED", 5, 2500);
    }

    @Test
    void commuteLeavesOutDeletedRides() {
        AnalyticsReport report = report("commute");

        assertThat(kpi(report, "rides").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "taken").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "filled").value()).isEqualByComparingTo("75");
        assertThat(kpi(report, "cancelled").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "rating").value()).isEqualByComparingTo("4");
        assertThat(report.charts().get(1).points()).singleElement()
                .satisfies(point -> assertThat(point.values().get(0)).isEqualByComparingTo("1"));
    }

    @Test
    void carpoolsAndRequests() {
        AnalyticsReport report = report("carpool");

        assertThat(kpi(report, "offers").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "taken").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "filled").value()).isEqualByComparingTo("66.7");
        assertThat(kpi(report, "matched").value()).isEqualByComparingTo("50");
    }

    @Test
    void bookedRides() {
        AnalyticsReport report = report("rides");

        assertThat(kpi(report, "requested").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "completed").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "no-driver").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "wait").value()).isEqualByComparingTo("8");
        assertThat(kpi(report, "fares").value()).isEqualByComparingTo("150");
    }

    @Test
    void schoolBusShowsTotalsOnly() {
        AnalyticsReport report = report("school-bus");

        assertThat(kpi(report, "buses").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "runs").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "expected").value()).isEqualByComparingTo("4");
        assertThat(kpi(report, "boarded").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "absent").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("no-drop", "not-marked");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L, 1L);
        assertThat(report.tables()).isEmpty();
    }

    @Test
    void communityTrips() {
        AnalyticsReport report = report("trips");

        assertThat(kpi(report, "bookings").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "travellers").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "cancelled").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "value").value()).isEqualByComparingTo("1000");
        assertThat(report.tables().get(0).rows()).hasSize(1);
    }

    private void ride(long id, long community, String status, int seats, int available, boolean deleted) {
        insert(jdbc, "commute_ride", "id", id, "driver_id", 1L, "community_id", community, "from_location", "A", "to_location", "B",
                "departure_time", NOW.minusDays(1), "ride_type", "OFFER", "total_seats", seats, "available_seats", available,
                "is_free", true, "status", status, "is_recurring", false, "ladies_only", false, "is_deleted", deleted, "version", 0L,
                "created_at", NOW.minusDays(2), "updated_at", NOW);
    }

    private void seat(long ride, String status) {
        insert(jdbc, "commute_booking", "ride_id", ride, "passenger_id", 1L, "seats_booked", 1, "status", status,
                "created_at", NOW.minusDays(2), "updated_at", NOW);
    }

    private void rating(long ride, int score) {
        insert(jdbc, "commute_rating", "ride_id", ride, "rater_id", 1L, "rated_id", 2L, "score", score, "created_at", NOW.minusDays(1));
    }

    private void offer(long community, int seats, int available) {
        insert(jdbc, "mobility_carpool_offer", "community_id", community, "driver_user_id", 1L, "origin", "A", "destination", "B",
                "journey_type", "AIRPORT", "departure_time", NOW_HERE.minusDays(1), "total_seats", seats, "available_seats", available,
                "price_per_seat", 0, "status", "COMPLETED", "max_detour_km", 5.0, "allow_cross_community", false,
                "parent_consent_required", false, "created_at", NOW_HERE.minusDays(2));
    }

    private void request(long community, String status) {
        insert(jdbc, "mobility_airport_ride_request", "community_id", community, "requester_id", 1L, "direction", "TO",
                "journey_type", "AIRPORT", "area", "A", "travel_at", NOW_HERE, "time_window_minutes", 30, "seats", 1, "luggage_count", 0,
                "status", status, "max_detour_km", 5.0, "allow_cross_community", false, "auto_reserve", false,
                "parent_consent_required", false, "guardian_consent_status", "NOT_REQUIRED", "created_at", NOW_HERE.minusDays(1));
    }

    private void taxi(long community, String status, Integer waitMinutes, Integer fare) {
        OffsetDateTime requested = NOW_HERE.minusDays(1);
        insert(jdbc, "mobility_trip", "trip_ref", "R" + next, "community_id", community, "passenger_id", 1L, "service_type", "CAB",
                "status", status, "pickup_lat", 0.0, "pickup_lng", 0.0, "pickup_address", "A", "dest_lat", 0.0, "dest_lng", 0.0,
                "dest_address", "B", "idempotency_key", "K" + next++, "base_fare", 0, "distance_fare", 0, "duration_fare", 0, "taxes", 0,
                "quoted_total", 0, "final_fare", fare, "payment_method", "CASH", "payment_status", "PENDING", "refund_status", "NONE",
                "platform_fee", 0, "driver_payout", 0, "settled", false, "requested_at", requested,
                "picked_up_at", waitMinutes == null ? null : requested.plusMinutes(waitMinutes));
    }

    private void bus(long id, long community) {
        insert(jdbc, "school_bus", "id", id, "community_id", community, "bus_number", "B" + id, "driver_name", "Driver",
                "school_name", "School", "route_name", "Route", "capacity", 30, "progress_percent", 0, "status", "IDLE",
                "created_at", NOW, "updated_at", NOW);
    }

    private void child(long bus, long child, LocalDate date, boolean pickedUp, String dropped, String notes) {
        insert(jdbc, "school_bus_trip_log", "bus_id", bus, "child_id", child, "direction", "FROM_SCHOOL", "trip_date", date,
                "child_picked_up", pickedUp, "dropped_off_at", dropped, "notes", notes, "created_at", NOW);
    }

    private void trip(String id, long community) {
        insert(jdbc, "community_trip", "id", id, "community_id", community, "title", "Trip", "category", "Beach", "destination", "Goa",
                "departure_date", "Jan 5, 2027", "departure_point", "Main gate", "total_seats", 20, "booked_seats", 2, "status", "UPCOMING",
                "price_per_person", 500,
                "created_at", NOW);
    }

    private void tripBooking(String trip, String status, int people, int amount) {
        insert(jdbc, "community_trip_booking", "id", "B" + next++, "trip_id", trip, "trip_title", "Trip", "destination", "Goa",
                "departure_date", "Jan 5, 2027", "participant_count", people, "total_amount", amount, "status", status,
                "booked_at", NOW.minusDays(1), "checked_in", false);
    }
}
