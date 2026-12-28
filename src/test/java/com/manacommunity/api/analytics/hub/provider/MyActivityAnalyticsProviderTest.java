package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class MyActivityAnalyticsProviderTest extends AnalyticsProviderTestBase {

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new MyActivityAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void overviewCountsOnlyCurrentUsersBookingsEventsOrdersAndTickets() {
        Timestamp inside = Timestamp.valueOf(LocalDateTime.of(TODAY.minusDays(1), TODAY_NOON.toLocalTime()));

        jdbc.update("""
                INSERT INTO manacommunity.resource_booking
                (booking_number, resource_id, booked_by, booking_date, start_time, end_time, status,
                 pay_later, cancelled_by_resident, is_recurring, community_id, created_at)
                VALUES ('BK-1', 1, ?, ?, ?, ?, 'CONFIRMED', FALSE, FALSE, FALSE, ?, ?),
                       ('BK-OTHER', 1, ?, ?, ?, ?, 'CONFIRMED', FALSE, FALSE, FALSE, ?, ?)
                """,
                USER, Date.valueOf(TODAY), Time.valueOf("09:00:00"), Time.valueOf("10:00:00"), COMMUNITY, inside,
                USER + 1, Date.valueOf(TODAY), Time.valueOf("10:00:00"), Time.valueOf("11:00:00"), COMMUNITY, inside);

        jdbc.update("""
                INSERT INTO manacommunity.event_booking_registrations
                (activity_title, user_id, community_id, participant_name, registration_source, override_used, created_at)
                VALUES ('Carnival', ?, ?, 'Resident A', 'SELF', FALSE, ?),
                       ('Carnival', ?, ?, 'Resident B', 'SELF', FALSE, ?)
                """,
                USER, COMMUNITY, inside,
                USER + 1, COMMUNITY, inside);

        jdbc.update("""
                INSERT INTO manacommunity.marketplace_orders
                (order_number, buyer_id, seller_id, community_id, status, subtotal_amount, total_amount, created_at)
                VALUES ('ORD-1', ?, 88, ?, 'DELIVERED', ?, ?, ?),
                       ('ORD-OTHER', ?, 88, ?, 'DELIVERED', ?, ?, ?)
                """,
                USER, COMMUNITY, BigDecimal.TEN, BigDecimal.TEN, inside,
                USER + 1, COMMUNITY, BigDecimal.TEN, BigDecimal.TEN, inside);

        jdbc.update("""
                INSERT INTO manacommunity.helpdesk_ticket
                (ticket_number, subject, description, category, priority, status, raised_by, community_id,
                 is_escalated, escalation_level, resident_signoff, urgency_score, sla_status, reopen_count, created_at)
                VALUES ('TK-1', 'Leak', 'Tap leak', 'PLUMBING', 'LOW', 'OPEN', ?, ?, FALSE, 0, FALSE, 1, 'ON_TRACK', 0, ?),
                       ('TK-OTHER', 'Leak', 'Pipe leak', 'PLUMBING', 'LOW', 'OPEN', ?, ?, FALSE, 0, FALSE, 1, 'ON_TRACK', 0, ?)
                """,
                USER, COMMUNITY, inside,
                USER + 1, COMMUNITY, inside);

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "bookings").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "events").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "orders").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "tickets").value()).isEqualByComparingTo("1");
    }
}
