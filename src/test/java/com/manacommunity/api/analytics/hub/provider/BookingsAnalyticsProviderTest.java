package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BookingsAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private static final long COURT = 1L;
    private static final long HALL = 2L;
    private static final long OTHER_COURT = 3L;

    private long nextBooking = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new BookingsAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        createClubhouseTables();
        ignoreForeignKeys();
        amenity(COURT, COMMUNITY, "Court");
        amenity(HALL, COMMUNITY, "Hall");
        amenity(OTHER_COURT, OTHER_COMMUNITY, "Court");
    }

    @Test
    void overviewCountsBookingsMadeAndTellsMissedFromCancelled() {
        booking(COMMUNITY, COURT, TODAY.minusDays(2), 18, "CHECKED_OUT", null, null);
        booking(COMMUNITY, COURT, TODAY.minusDays(2), 7, "CANCELLED", "NO_SHOW", null);
        booking(COMMUNITY, COURT, TODAY.plusDays(2), 7, "CANCELLED", "Rain", NOW.minusDays(1));
        booking(COMMUNITY, HALL, TODAY.plusDays(2), 7, "CONFIRMED", null, null);
        booking(OTHER_COMMUNITY, OTHER_COURT, TODAY.plusDays(2), 7, "CONFIRMED", null, null);

        AnalyticsReport report = report("overview");

        assertThat(kpi(report, "made").value()).isEqualByComparingTo("4");
        assertThat(kpi(report, "upcoming").value()).isEqualByComparingTo("1");
        assertThat(report.charts().get(0).points()).extracting(point -> point.values().get(1).intValue())
                .satisfies(cancelled -> assertThat(cancelled.stream().mapToInt(Integer::intValue).sum()).isEqualTo(1));
        assertThat(report.charts().get(1).points()).extracting(AnalyticsReport.Point::label)
                .containsExactlyInAnyOrder("Checked out", "Missed", "Cancelled", "Confirmed");
    }

    @Test
    void amenitiesAddUpHoursAndFindTheUnused() {
        booking(COMMUNITY, COURT, TODAY.minusDays(2), 18, "CHECKED_OUT", null, null);
        booking(COMMUNITY, COURT, TODAY.minusDays(1), 18, "CONFIRMED", null, null);
        booking(COMMUNITY, COURT, TODAY.minusDays(1), 7, "CANCELLED", "NO_SHOW", null);
        booking(OTHER_COMMUNITY, OTHER_COURT, TODAY.minusDays(1), 18, "CONFIRMED", null, null);

        AnalyticsReport report = report("amenities");

        assertThat(kpi(report, "open").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "bookings").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "hours").value()).isEqualByComparingTo("4");
        assertThat(kpi(report, "unused").value()).isEqualByComparingTo("1");
        assertThat(report.tables().get(0).rows()).singleElement().satisfies(row -> {
            assertThat(row.get("amenity")).isEqualTo("Court");
            assertThat(((Number) row.get("bookings")).intValue()).isEqualTo(2);
            assertThat(((Number) row.get("missed")).intValue()).isEqualTo(1);
        });
    }

    @Test
    void busyTimesGroupByHourAndWeekday() {
        LocalDate saturday = TODAY.with(java.time.temporal.TemporalAdjusters.previous(java.time.DayOfWeek.SATURDAY));
        booking(COMMUNITY, COURT, saturday, 18, "CHECKED_OUT", null, null);
        booking(COMMUNITY, COURT, saturday.minusDays(1), 7, "CHECKED_OUT", null, null);
        booking(OTHER_COMMUNITY, OTHER_COURT, saturday, 9, "CHECKED_OUT", null, null);

        AnalyticsReport report = report("busy-times");

        assertThat(kpi(report, "evening").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "weekend").value()).isEqualByComparingTo("50");
        assertThat(report.charts().get(0).points()).extracting(AnalyticsReport.Point::label).containsExactly("07:00", "18:00");
        assertThat(report.charts().get(1).points()).extracting(AnalyticsReport.Point::label).containsExactly("Friday", "Saturday");
    }

    @Test
    void cancellationsKeepMissedAndUnpaidApart() {
        booking(COMMUNITY, COURT, TODAY.minusDays(1), 18, "CHECKED_OUT", null, null);
        booking(COMMUNITY, COURT, TODAY.minusDays(1), 7, "CANCELLED", "NO_SHOW", null);
        booking(COMMUNITY, COURT, TODAY.plusDays(20), 7, "CANCELLED", "Rain", NOW.minusDays(1));
        booking(COMMUNITY, HALL, TODAY.plusDays(20), 7, "CANCELLED", "PAYMENT_HOLD_EXPIRED", NOW.minusDays(1));
        booking(OTHER_COMMUNITY, OTHER_COURT, TODAY.plusDays(20), 7, "CANCELLED", "Rain", NOW.minusDays(1));

        AnalyticsReport report = report("cancellations");

        assertThat(kpi(report, "cancelled").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "missed").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "missed-share").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "unpaid").value()).isEqualByComparingTo("1");
        assertThat(report.charts().get(1).points()).extracting(AnalyticsReport.Point::label).containsExactly("Over a week before");
    }

    @Test
    void revenueCountsOnlyPaidBookings() {
        payment(booking(COMMUNITY, COURT, TODAY.minusDays(1), 18, "CHECKED_OUT", null, null), "PAID", "500");
        payment(booking(COMMUNITY, HALL, TODAY.minusDays(1), 18, "CHECKED_OUT", null, null), "PENDING", "300");
        payment(booking(COMMUNITY, HALL, TODAY.plusDays(1), 18, "CANCELLED", "Rain", NOW), "REFUND_PENDING", "200");
        payment(booking(OTHER_COMMUNITY, OTHER_COURT, TODAY.minusDays(1), 18, "CHECKED_OUT", null, null), "PAID", "9000");

        AnalyticsReport report = report("revenue");

        assertThat(kpi(report, "collected").value()).isEqualByComparingTo("500");
        assertThat(kpi(report, "paid").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "due").value()).isEqualByComparingTo("300");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactly("refunds", "used-unpaid");
    }

    @Test
    void clubhouseCountsSettledSalesInRupees() {
        sale(COMMUNITY, "CAPTURED", 25_050);
        sale(COMMUNITY, "HELD_FOR_REVIEW", 70_000);
        sale(COMMUNITY, "VOIDED", 80_000);
        sale(OTHER_COMMUNITY, "CAPTURED", 90_000);
        guestPass(COMMUNITY, "CONSUMED", 1);
        guestPass(COMMUNITY, "ACTIVE", 0);
        guestPass(COMMUNITY, "CANCELLED", 0);
        guestPass(OTHER_COMMUNITY, "CONSUMED", 1);

        AnalyticsReport report = report("clubhouse");

        assertThat(kpi(report, "sales").value()).isEqualByComparingTo("250.50");
        assertThat(kpi(report, "orders").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "guest-passes").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "guest-charges").value()).isEqualByComparingTo("236");
        assertThat(kpi(report, "guest-used").value()).isEqualByComparingTo("50");
        assertThat(report.attention()).singleElement().satisfies(held -> assertThat(held.count()).isEqualTo(1));
    }

    /** The shared test database has no clubhouse schema. Columns as in V581__clubhouse_pos_and_guest_pass_schema.sql. */
    private void createClubhouseTables() {
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS clubhouse");
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS clubhouse.pos_orders (order_id UUID PRIMARY KEY, society_id BIGINT NOT NULL,
                    flat_id BIGINT NOT NULL, unit_code VARCHAR(40) NOT NULL, terminal_id VARCHAR(80) NOT NULL,
                    outlet_name VARCHAR(80) NOT NULL, client_tx_uuid VARCHAR(80) NOT NULL, items_summary VARCHAR(500) NOT NULL,
                    subtotal_paise BIGINT NOT NULL, gst_paise BIGINT NOT NULL, total_paise BIGINT NOT NULL,
                    settlement_mode VARCHAR(30) NOT NULL, auth_method VARCHAR(30) NOT NULL, status VARCHAR(20) NOT NULL,
                    provisional_offline BOOLEAN NOT NULL, offline_overrun BOOLEAN NOT NULL,
                    prev_order_hash VARCHAR(64) NOT NULL, hash_chain_digest VARCHAR(64) NOT NULL,
                    ordered_at TIMESTAMP WITH TIME ZONE NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL)""");
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS clubhouse.guest_access_passes (pass_id UUID PRIMARY KEY, society_id BIGINT NOT NULL,
                    facility_code VARCHAR(50) NOT NULL, flat_id BIGINT NOT NULL, unit_code VARCHAR(40) NOT NULL,
                    billing_month VARCHAR(7) NOT NULL, visit_date DATE NOT NULL, guest_name VARCHAR(120) NOT NULL,
                    pricing_tier VARCHAR(30) NOT NULL, unit_price_paise BIGINT NOT NULL, gst_paise BIGINT NOT NULL,
                    total_paise BIGINT NOT NULL, jti VARCHAR(80) NOT NULL, qr_token VARCHAR(2000) NOT NULL,
                    status VARCHAR(20) NOT NULL, entry_count INTEGER NOT NULL, max_entries INTEGER NOT NULL,
                    valid_from TIMESTAMP WITH TIME ZONE NOT NULL, valid_until TIMESTAMP WITH TIME ZONE NOT NULL,
                    created_at TIMESTAMP WITH TIME ZONE NOT NULL)""");
    }

    private void amenity(long id, long community, String name) {
        jdbc.update("INSERT INTO manacommunity.resource (id, community_id, name, status, deleted, allow_pay_later, auto_cancel,"
                + " approval_required, deposit_required, payment_required, allow_waitlist, allow_guest, qr_check_in,"
                + " recurring_booking_allowed, created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', FALSE, FALSE, FALSE, FALSE,"
                + " FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, ?, ?)", id, community, name, NOW, NOW);
    }

    /** Two hours from the given hour, booked three days ago. */
    private long booking(long community, long amenity, LocalDate date, int hour, String status, String reason,
                         LocalDateTime cancelled) {
        long id = nextBooking++;
        jdbc.update("INSERT INTO manacommunity.resource_booking (id, community_id, booking_number, resource_id, booked_by,"
                + " booking_date, start_time, end_time, status, cancellation_reason, cancelled_at, pay_later,"
                + " cancelled_by_resident, is_recurring, created_at, updated_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, FALSE, FALSE, FALSE, ?, ?)",
                id, community, "B-" + id, amenity, USER, date, LocalTime.of(hour, 0), LocalTime.of(hour + 2, 0), status, reason,
                cancelled, NOW.minusDays(3), NOW);
        return id;
    }

    private void payment(long booking, String status, String amount) {
        jdbc.update("UPDATE manacommunity.resource_booking SET payment_status = ?, total_amount = CAST(? AS NUMERIC(10, 2))"
                + " WHERE id = ?", status, amount, booking);
    }

    private void sale(long community, String status, long paise) {
        jdbc.update("INSERT INTO clubhouse.pos_orders (order_id, society_id, flat_id, unit_code, terminal_id, outlet_name,"
                + " client_tx_uuid, items_summary, subtotal_paise, gst_paise, total_paise, settlement_mode, auth_method, status,"
                + " provisional_offline, offline_overrun, prev_order_hash, hash_chain_digest, ordered_at, created_at)"
                + " VALUES (?, ?, 1, 'A-1', 'T1', 'Cafe', ?, 'Tea', ?, 0, ?, 'FLAT_LEDGER', 'QR', ?, FALSE, FALSE, 'x', 'y', ?, ?)",
                UUID.randomUUID(), community, UUID.randomUUID().toString(), paise, paise, status, NOW.minusDays(1), NOW);
    }

    private void guestPass(long community, String status, int entries) {
        jdbc.update("INSERT INTO clubhouse.guest_access_passes (pass_id, society_id, facility_code, flat_id, unit_code,"
                + " billing_month, visit_date, guest_name, pricing_tier, unit_price_paise, gst_paise, total_paise, jti, qr_token,"
                + " status, entry_count, max_entries, valid_from, valid_until, created_at)"
                + " VALUES (?, ?, 'POOL', 1, 'A-1', '2026-01', ?, 'Guest', 'WEEKDAY', 10000, 1800, 11800, ?, ?, ?, ?, 1, ?, ?, ?)",
                UUID.randomUUID(), community, TODAY.minusDays(1), UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                status, entries, NOW, NOW, NOW);
    }
}
