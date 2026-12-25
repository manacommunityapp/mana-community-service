package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class SummaryAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new SummaryAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void overviewOperationsAndFinancialsAggregateOnlyOwnSociety() {
        user(COMMUNITY, "PENDING");
        user(OTHER_COMMUNITY, "PENDING");

        ticket(COMMUNITY, "OPEN", "HIGH");
        ticket(OTHER_COMMUNITY, "OPEN", "HIGH");

        long inv1 = invoice(COMMUNITY, new BigDecimal("5000.00"), TODAY.minusDays(5), "UNPAID");
        invoice(OTHER_COMMUNITY, new BigDecimal("25000.00"), TODAY.minusDays(5), "UNPAID");

        paymentOrder(COMMUNITY, inv1, new BigDecimal("2000.00"), "SUCCESS");
        paymentOrder(OTHER_COMMUNITY, 999L, new BigDecimal("10000.00"), "SUCCESS");

        expense(COMMUNITY, "UTILITIES", new BigDecimal("3500.00"), "APPROVED");
        expense(OTHER_COMMUNITY, "UTILITIES", new BigDecimal("9500.00"), "APPROVED");

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "residents").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "open-tickets").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "overdue-dues").value()).isEqualByComparingTo("3000.00");

        AnalyticsReport ops = report("operations");
        assertThat(kpi(ops, "raised").value()).isEqualByComparingTo("1");

        AnalyticsReport fin = report("financials");
        assertThat(kpi(fin, "billed").value()).isEqualByComparingTo("5000.00");
        assertThat(kpi(fin, "gateway-collected").value()).isEqualByComparingTo("2000.00");
        assertThat(kpi(fin, "overdue").value()).isEqualByComparingTo("3000.00");
        assertThat(kpi(fin, "expenses").value()).isEqualByComparingTo("3500.00");
    }

    private void user(long communityId, String kyc) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.app_user (id, full_name, email, phone, password_hash, date_of_birth,"
                        + " gender, role, kyc_status, community_id, is_active, failed_login_attempts, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, "Resident " + id, "res" + id + "@test.local", "88888" + String.format("%05d", id),
                "hash", TODAY.minusYears(30), "OTHER", "USER", kyc, communityId, true, 0,
                NOW.minusDays(2), NOW.minusDays(2));
    }

    private void ticket(long communityId, String status, String priority) {
        long id = nextId++;
        jdbc.update("""
                INSERT INTO manacommunity.helpdesk_ticket (ticket_number, subject, description, category, priority,
                    status, raised_by, community_id, created_at, updated_at, is_escalated, escalation_level,
                    resident_signoff, urgency_score, sla_status, reopen_count)
                VALUES (?, 'Leak', 'Leak details', 'PLUMBING', ?, ?, ?, ?, ?, ?, FALSE, 0, FALSE, 0, 'ON_TRACK', 0)""",
                "TKT-" + id, priority, status, USER, communityId, NOW.minusHours(3), NOW.minusHours(3));
    }

    private long invoice(long communityId, BigDecimal total, LocalDate dueDate, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.invoice (id, invoice_number, community_id, resident_id,"
                        + " taxable_amount, cgst, sgst, total_amount, due_date, status, generated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, "INV-" + id, communityId, USER, total, BigDecimal.ZERO, BigDecimal.ZERO,
                total, dueDate, status, NOW.minusHours(4));
        return id;
    }

    private void paymentOrder(long communityId, long billId, BigDecimal amount, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.payment_order (id, community_id, idempotency_key, gateway,"
                        + " reference_type, reference_id, payer_user_id, amount, currency, status, refunded_amount,"
                        + " gross_amount, convenience_fee_amount, refund_attempts, created_at, updated_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, communityId, "KEY-" + id, "RAZORPAY", "MAINTENANCE_BILL", billId, USER, amount, "INR",
                status, BigDecimal.ZERO, amount, BigDecimal.ZERO, 0, OffsetDateTime.now().minusHours(2), OffsetDateTime.now());
    }

    private void expense(long communityId, String category, BigDecimal amount, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.society_expense (id, community_id, category, amount, status,"
                        + " maker_date, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?)",
                id, communityId, category, amount, status, TODAY, NOW.minusHours(2), NOW.minusHours(2));
    }
}
