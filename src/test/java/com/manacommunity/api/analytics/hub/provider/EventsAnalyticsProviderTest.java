package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class EventsAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new EventsAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void overviewAndAttendanceRespectStatusAndSociety() {
        long e1 = event(COMMUNITY, "Annual Gala", "FESTIVAL", "PUBLISHED", TODAY.plusDays(5));
        event(OTHER_COMMUNITY, "Other Gala", "FESTIVAL", "PUBLISHED", TODAY.plusDays(5));

        reg(COMMUNITY, e1, "Annual Gala", "CONFIRMED", "PAID", 250.0, 2, true);
        reg(COMMUNITY, e1, "Annual Gala", "CANCELLED", "PAID", 250.0, 1, false);
        reg(OTHER_COMMUNITY, e1, "Other Gala", "CONFIRMED", "PAID", 500.0, 3, true);

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "created").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "upcoming").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "registrations").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "fees").value()).isEqualByComparingTo("250");

        AnalyticsReport attendance = report("attendance");
        assertThat(kpi(attendance, "headcount").value()).isEqualByComparingTo("2");
        assertThat(kpi(attendance, "checked-in").value()).isEqualByComparingTo("1");
        assertThat(kpi(attendance, "cancelled").value()).isEqualByComparingTo("1");
    }

    @Test
    void fundraisingAndOperationsUseRealStatusColumnsAndScope() {
        long e1 = event(COMMUNITY, "Diwali Fair", "CULTURAL", "PUBLISHED", TODAY.plusDays(10));
        sponsor(COMMUNITY, e1, "Acme Corp", "GOLD", "CONFIRMED", 10000.0, 7500.0);
        sponsor(COMMUNITY, e1, "Skipped Sponsor", "SILVER", "DECLINED", 5000.0, 0.0);
        sponsor(OTHER_COMMUNITY, e1, "Other Sponsor", "PLATINUM", "CONFIRMED", 50000.0, 50000.0);

        expense(COMMUNITY, e1, "Stage lights", 4000.0, "PAID", "APPROVED");
        expense(COMMUNITY, e1, "Stale column ignored", 9000.0, "PENDING", "PAID");
        expense(OTHER_COMMUNITY, e1, "Other spend", 12000.0, "PAID", "APPROVED");

        volunteer(COMMUNITY, e1, "CHECKED_IN");
        volunteer(COMMUNITY, e1, "ASSIGNED");
        volunteer(OTHER_COMMUNITY, e1, "CHECKED_IN");

        AnalyticsReport fundraising = report("fundraising");
        assertThat(kpi(fundraising, "sponsors").value()).isEqualByComparingTo("1");
        assertThat(kpi(fundraising, "pledged").value()).isEqualByComparingTo("10000");
        assertThat(kpi(fundraising, "received").value()).isEqualByComparingTo("7500");

        AnalyticsReport ops = report("operations");
        assertThat(kpi(ops, "approved-spend").value()).isEqualByComparingTo("4000");
        assertThat(kpi(ops, "pending-spend").value()).isEqualByComparingTo("9000");
        assertThat(kpi(ops, "volunteers").value()).isEqualByComparingTo("2");
        assertThat(kpi(ops, "volunteers-checked").value()).isEqualByComparingTo("1");
    }

    @Test
    void poojaTracksBookingsAndFeesOnlyForOwnSociety() {
        poojaBooking(COMMUNITY, "Morning Abhishek", "Pooja", "CONFIRMED", "PAID", 501.0, 4);
        poojaBooking(COMMUNITY, "Evening Aarti", "Pooja", "CANCELLED", "PAID", 251.0, 2);
        poojaBooking(OTHER_COMMUNITY, "Other Pooja", "Pooja", "CONFIRMED", "PAID", 999.0, 5);

        AnalyticsReport report = report("pooja");
        assertThat(kpi(report, "bookings").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "devotees").value()).isEqualByComparingTo("4");
        assertThat(kpi(report, "fees").value()).isEqualByComparingTo("501");
        assertThat(kpi(report, "cancelled").value()).isEqualByComparingTo("1");
    }

    private long event(long communityId, String title, String type, String status, java.time.LocalDate startDate) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.event_community (id, community_id, title, type, status, start_date,"
                        + " price_type, location_type, created_by, created_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, communityId, title, type, status, startDate, "PAID", "IN_PERSON", USER, NOW.minusDays(1));
        return id;
    }

    private void reg(long communityId, long eventId, String title, String status, String payStatus,
                     double fee, int count, boolean checkedIn) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.event_booking_registrations (id, reg_code, main_event_id, activity_title,"
                        + " community_id, participant_name, devotee_count, booking_fee, payment_status, status,"
                        + " registration_source, override_used, checked_in, checked_in_at, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, "REG-" + id, eventId, title, communityId, "Resident", count, fee, payStatus, status,
                "SELF", false, checkedIn, checkedIn ? NOW.minusHours(2) : null, NOW.minusHours(4));
    }

    private void poojaBooking(long communityId, String slotName, String category, String status, String payStatus,
                              double fee, int devotees) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.event_pooja_user_registrations (id, reg_code, community_id, participant_name,"
                        + " category, pooja_slot_name, devotee_count, booking_fee, payment_status, status,"
                        + " registration_source, override_used, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, "PJ-" + id, communityId, "Devotee", category, slotName, devotees, fee, payStatus, status,
                "SELF", false, NOW.minusHours(3));
    }

    private void sponsor(long communityId, long eventId, String name, String tier, String sponsorStatus,
                         double pledged, double received) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.event_sponsor (id, event_id, name, sponsor_tier, sponsor_status,"
                        + " amount_pledged, amount_received, community_id, created_by, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, eventId, name, tier, sponsorStatus, pledged, received, communityId, USER, NOW.minusDays(1));
    }

    private void expense(long communityId, long eventId, String desc, double amount, String expenseStatus, String staleStatus) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.event_expense (id, event_id, description, category, amount,"
                        + " expense_status, status, funding_source, community_id, created_by, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, eventId, desc, "Stage", amount, expenseStatus, staleStatus, "SOCIETY_FUNDED", communityId, USER, NOW.minusDays(1));
    }

    private void volunteer(long communityId, long eventId, String volunteerStatus) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.event_volunteer (id, event_id, user_id, role, zone, volunteer_status,"
                        + " community_id, created_at) VALUES (?,?,?,?,?,?,?,?)",
                id, eventId, USER + id, "Coordinator", "Gate", volunteerStatus, communityId, NOW.minusDays(1));
    }
}
