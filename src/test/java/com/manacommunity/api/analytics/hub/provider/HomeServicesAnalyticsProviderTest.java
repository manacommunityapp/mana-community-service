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

class HomeServicesAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new HomeServicesAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void bookingsFollowEachBookingToItsEnd() {
        booking("b1", COMMUNITY, "w1", "COMPLETED", NOW.minusDays(4), NOW.minusDays(3));
        booking("b2", COMMUNITY, "w1", "CANCELLED_BY_WORKER", NOW.minusDays(4), null);
        booking("b3", COMMUNITY, "w1", "REQUESTED", NOW.minusDays(4), null);
        booking("b4", COMMUNITY, "w1", "CONFIRMED", NOW.minusDays(4), null);
        booking("b5", OTHER_COMMUNITY, "w2", "REQUESTED", NOW.minusDays(4), null);

        AnalyticsReport report = report("bookings");

        assertThat(kpi(report, "booked").value()).isEqualByComparingTo("4");
        assertThat(kpi(report, "completed").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "cancelled").value()).isEqualByComparingTo("25");
        assertThat(kpi(report, "active").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).singleElement().satisfies(waiting -> assertThat(waiting.count()).isEqualTo(1));
    }

    @Test
    void helpersAreRatedOnReviewsGiven() {
        helper("w1", COMMUNITY, "Asha", "VERIFIED");
        helper("w2", COMMUNITY, "Ravi", "PENDING");
        helper("w3", OTHER_COMMUNITY, "Mina", "PENDING");
        booking("b1", COMMUNITY, "w1", "COMPLETED", NOW.minusDays(4), NOW.minusDays(3));
        booking("b2", COMMUNITY, "w1", "REJECTED", NOW.minusDays(4), null);
        review("r1", "w1", "4");
        review("r2", "w1", "3");
        review("r3", "w3", "1");
        for (long community : new long[]{COMMUNITY, OTHER_COMMUNITY}) {
            jdbc.update("INSERT INTO manacommunity.home_service_reports (id, community_id, worker_id, reporter_user_id,"
                + " category,"
                    + " severity, description, status, created_at) VALUES (?, ?, 'w1', 'u1', 'QUALITY', 'HIGH', 'x',"
                + " 'OPEN', ?)",
                    "p" + community, String.valueOf(community), NOW.minusDays(1));
        }

        AnalyticsReport report = report("helpers");

        assertThat(kpi(report, "helpers").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "verified").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "rating").value()).isEqualByComparingTo("3.5");
        assertThat(kpi(report, "reports").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("serious", "unverified");
        assertThat(report.tables().get(0).rows()).singleElement().satisfies(row -> {
            assertThat(row.get("helper")).isEqualTo("Asha");
            assertThat(((Number) row.get("booked")).intValue()).isEqualTo(2);
            assertThat(((Number) row.get("completed")).intValue()).isEqualTo(1);
            assertThat(((Number) row.get("rating")).doubleValue()).isEqualTo(3.5);
        });
    }

    @Test
    void requestsLeaveOutDraftsAndCountInstantHelp() {
        request(COMMUNITY, "SUBMITTED");
        request(COMMUNITY, "COMPLETED");
        request(COMMUNITY, "DRAFT");
        request(OTHER_COMMUNITY, "SUBMITTED");
        for (long community : new long[]{COMMUNITY, OTHER_COMMUNITY}) {
            jdbc.update("INSERT INTO manacommunity.work_order (service_request_id, provider_id, community_id, status,"
                + " actual_end, resident_signoff, provider_signoff,"
                    + " created_at, updated_at) VALUES (?, 1, ?, 'COMPLETED', ?, FALSE, FALSE, ?, ?)",
                    community, community, NOW.minusDays(1), NOW, NOW);
            instantHelp(community, "COMPLETED");
        }
        instantHelp(COMMUNITY, "CANCELLED");

        AnalyticsReport report = report("requests");

        assertThat(kpi(report, "requested").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "jobs-done").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "open").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "instant").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "instant-done").value()).isEqualByComparingTo("50");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("unassigned");
    }

    @Test
    void dailyHelpCountsDaysWorkedAndAway() {
        staff(1L, COMMUNITY, "MAID", "ACTIVE", false);
        staff(2L, COMMUNITY, "COOK", "ACTIVE", true);
        staff(3L, COMMUNITY, "COOK", "TERMINATED", false);
        staff(4L, OTHER_COMMUNITY, "MAID", "ACTIVE", false);
        attendance(1L, TODAY, "CHECKED_IN");
        attendance(1L, TODAY.minusDays(1), "CHECKED_OUT");
        attendance(2L, TODAY.minusDays(1), "ABSENT");
        attendance(2L, TODAY.minusDays(2), "ON_LEAVE");
        attendance(4L, TODAY, "CHECKED_IN");

        AnalyticsReport report = report("daily-help");

        assertThat(kpi(report, "staff").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "visits").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "present").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "inside").value()).isEqualByComparingTo("1");
        assertThat(report.attention()).singleElement().satisfies(police -> assertThat(police.count()).isEqualTo(1));
    }

    @Test
    void vehicleCareLeavesOutUnpaidBookings() {
        jdbc.update("INSERT INTO manacommunity.vehicle_service_catalog (id, name, duration_minutes, base_price,"
                + " community_price,"
                + " is_popular, plan_eligible, is_active, sort_order, created_at, updated_at)"
                + " VALUES (1, 'Wash', 30, 300, 250, FALSE, FALSE, TRUE, 0, ?, ?)", NOW, NOW);
        vehicleBooking("V1", COMMUNITY, "COMPLETED", "250", 5);
        vehicleBooking("V2", COMMUNITY, "CONFIRMED", "300", null);
        vehicleBooking("V3", COMMUNITY, "PENDING_PAYMENT", "700", null);
        vehicleBooking("V4", COMMUNITY, "CANCELLED", "900", null);
        vehicleBooking("V5", OTHER_COMMUNITY, "COMPLETED", "9000", 1);

        AnalyticsReport report = report("vehicle-care");

        assertThat(kpi(report, "booked").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "value").value()).isEqualByComparingTo("550");
        assertThat(kpi(report, "rating").value()).isEqualByComparingTo("5");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("unassigned");
        assertThat(report.tables().get(0).rows()).hasSize(1);
    }

    @Test
    void petsShowVaccinationsRunOutAndDue() {
        pet(1L, COMMUNITY, "ACTIVE", TODAY.plusDays(10));
        pet(2L, COMMUNITY, "ACTIVE", TODAY.minusDays(1));
        pet(3L, COMMUNITY, "INACTIVE", TODAY.minusDays(1));
        pet(4L, OTHER_COMMUNITY, "ACTIVE", TODAY.minusDays(1));
        for (long community : new long[]{COMMUNITY, OTHER_COMMUNITY}) {
            jdbc.update("INSERT INTO manacommunity.pet_vaccination (pet_id, community_id, vaccine_name, given_on, created_at)"
                    + " VALUES (1, ?, 'Rabies', ?, ?)", community, TODAY.minusDays(1), NOW);
        }

        AnalyticsReport report = report("pets");

        assertThat(kpi(report, "pets").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "vaccinations").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "covered").value()).isEqualByComparingTo("50");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key, AnalyticsReport.Attention::count)
                .containsExactly(tuple("expired", 1L), tuple("due", 1L));
    }

    private void booking(String id, long community, String helper, String status, LocalDateTime created, LocalDateTime completed) {
        jdbc.update("INSERT INTO manacommunity.home_service_bookings (pricing_model, id, community_id, resident_user_id,"
                + " flat_number, worker_id,"
                + " category_id, booking_type, start_date, start_time, end_time, price, status, completion_attempts,"
                + " completed_at,"
                + " created_at) VALUES ('PER_VISIT', ?, ?, 'u1', 'A-1', ?, 'c1', 'ONE_TIME', ?, '09:00:00', '10:00:00',"
                + " 300, ?, 0, ?, ?)",
                id, String.valueOf(community), helper, TODAY, status, completed, created);
    }

    private void helper(String id, long community, String name, String verification) {
        jdbc.update("INSERT INTO manacommunity.home_service_workers (worker_type, id, community_id, display_name,"
                + " primary_phone,"
                + " verification_status, rating, is_active) VALUES ('COMMUNITY_WORKER', ?, ?, ?, '0', ?, 5.0, TRUE)",
                id, String.valueOf(community), name, verification);
    }

    private void review(String id, String helper, String rating) {
        jdbc.update("INSERT INTO manacommunity.home_service_reviews (id, reviewer_user_id, reviewee_worker_id, rating,"
                + " created_at)"
                + " VALUES (?, 'u1', ?, CAST(? AS NUMERIC(3, 2)), ?)", id, helper, rating, NOW.minusDays(1));
    }

    private void request(long community, String status) {
        jdbc.update("INSERT INTO manacommunity.service_request (urgency, community_id, requester_id, category_id, title,"
                + " status, created_at,"
                + " updated_at) VALUES ('NORMAL', ?, 1, 1, 'Leak', ?, ?, ?)", community, status, NOW.minusDays(3), NOW);
    }

    private void instantHelp(long community, String status) {
        jdbc.update("INSERT INTO manacommunity.insta_help_booking (booking_ref, community_id, resident_id, service_type,"
                + " duration,"
                + " status, booked_at) VALUES (?, ?, 1, 'CLEANING', 'ONE_HOUR', ?, ?)",
                status + community, community, status, NOW.minusDays(1));
    }

    private void staff(long id, long community, String role, String status, boolean policeVerified) {
        jdbc.update("INSERT INTO manacommunity.domestic_staff (created_at, id, community_id, name, role, status,"
                + " verified, police_verified,"
                + " aadhaar_on_file, rating, review_count) VALUES (CURRENT_TIMESTAMP, ?, ?, 'S', ?, ?, TRUE, ?, FALSE, 0, 0)",
                id, community, role, status, policeVerified);
    }

    private void attendance(long staff, LocalDate date, String status) {
        jdbc.update("INSERT INTO manacommunity.staff_attendance (created_at, staff_id, date, status) VALUES"
                + " (CURRENT_TIMESTAMP, ?, ?, ?)", staff, date, status);
    }

    private void vehicleBooking(String number, long community, String status, String amount, Integer rating) {
        jdbc.update("INSERT INTO manacommunity.vehicle_care_booking (addon_amount, booking_number, resident_id,"
                + " community_id, vehicle_id,"
                + " service_id, slot_id, status, base_amount, total_amount, rating, created_at, updated_at)"
                + " VALUES (0, ?, 1, ?, 1, 1, 1, ?, 0, CAST(? AS NUMERIC(10, 2)), ?, ?, ?)",
                number, community, status, amount, rating, NOW.minusDays(1), NOW);
    }

    private void pet(long id, long community, String status, LocalDate vaccineEnds) {
        jdbc.update("INSERT INTO manacommunity.pet (registration_date, id, community_id, owner_id, name, species, status,"
                + " is_vaccinated,"
                + " vaccine_expiry_date, created_at, updated_at) VALUES (CURRENT_DATE, ?, ?, 1, 'Bruno', 'DOG', ?, TRUE,"
                + " ?, ?, ?)",
                id, community, status, vaccineEnds, NOW.minusDays(2), NOW);
    }
}
