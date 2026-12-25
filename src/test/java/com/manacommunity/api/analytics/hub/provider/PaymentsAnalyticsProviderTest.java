package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Map;

import static com.manacommunity.api.analytics.hub.provider.MoneyRecords.amount;
import static org.assertj.core.api.Assertions.assertThat;

class PaymentsAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private MoneyRecords records;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new PaymentsAnalyticsProvider(sql);
    }

    @BeforeEach
    void payments() {
        ignoreForeignKeys();
        records = new MoneyRecords(jdbc);
        records.payment(COMMUNITY, USER, "MAINTENANCE_BILL", 1, "CASHFREE", "SUCCESS", 1000, 0, 2);
        records.payment(COMMUNITY, USER, "MAINTENANCE_BILL", 2, "MANUAL", "SUCCESS", 500, 0, 3);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 3, "CASHFREE", "PARTIALLY_REFUNDED", 300, 100, 4);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 4, "CASHFREE", "REFUNDED", 200, 200, 4);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 5, "RAZORPAY", "REFUND_PENDING", 400, 0, 5);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 6, "CASHFREE", "FAILED", 700, 0, 5);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 7, "CASHFREE", "VOIDED", 800, 0, 5);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 8, "CASHFREE", "EXPIRED", 900, 0, 6);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 9, "CASHFREE", "INITIATED", 60, 0, 6);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 10, "CASHFREE", "SUCCESS", 40, 0, 45);
        records.payment(OTHER_COMMUNITY, USER, "MAINTENANCE_BILL", 11, "CASHFREE", "SUCCESS", 9000, 0, 2);
    }

    @Test
    void refundsAreShownBesideThePaymentsThatSucceeded() {
        AnalyticsReport report = report("overview");

        assertThat(kpi(report, "started").value()).isEqualByComparingTo("9");
        assertThat(kpi(report, "started").previous()).isEqualByComparingTo("1");
        assertThat(kpi(report, "successful").value()).isEqualByComparingTo("5");
        assertThat(kpi(report, "success-rate").value()).isEqualByComparingTo("55.6");
        assertThat(kpi(report, "paid").value()).isEqualByComparingTo("2400");
        assertThat(kpi(report, "refunded").value()).isEqualByComparingTo("300");
        assertThat(kpi(report, "net").value()).isEqualByComparingTo("2100");
    }

    @Test
    void failuresAndRefunds() {
        AnalyticsReport failures = report("failures");
        assertThat(kpi(failures, "failed").value()).isEqualByComparingTo("1");
        assertThat(kpi(failures, "failure-rate").value()).isEqualByComparingTo("11.1");
        assertThat(kpi(failures, "failed-amount").value()).isEqualByComparingTo("700");
        assertThat(kpi(failures, "expired").value()).isEqualByComparingTo("1");
        assertThat(kpi(failures, "unfinished").value()).isEqualByComparingTo("1");
        assertThat(failures.tables().get(1).rows().get(0).get("name")).isEqualTo("Event registration");

        AnalyticsReport refunds = report("refunds");
        assertThat(kpi(refunds, "refunded").value()).isEqualByComparingTo("300");
        assertThat(kpi(refunds, "payments").value()).isEqualByComparingTo("2");
        assertThat(kpi(refunds, "share").value()).isEqualByComparingTo("12.5");
        assertThat(kpi(refunds, "waiting").value()).isEqualByComparingTo("400");
    }

    @Test
    void societyBillsAreKeptApartFromOtherPayments() {
        AnalyticsReport report = report("sources");

        assertThat(kpi(report, "society-bills").value()).isEqualByComparingTo("1500");
        assertThat(kpi(report, "other").value()).isEqualByComparingTo("600");
        assertThat(kpi(report, "office").value()).isEqualByComparingTo("500");
        Map<String, Object> first = report.tables().get(1).rows().get(0);
        assertThat(first.get("name")).isEqualTo("Maintenance bill");
        assertThat(amount(first.get("net"))).isEqualByComparingTo("1500");
    }

    @Test
    void settlementsShowWhatTheGatewayKept() {
        settlement(COMMUNITY, 1000, 20, 4, 976, "PENDING");
        settlement(COMMUNITY, 1000, null, null, 1000, "RECONCILED");
        settlement(OTHER_COMMUNITY, 5000, 100, 18, 4882, "PENDING");
        AnalyticsReport report = report("settlements");

        assertThat(kpi(report, "gross").value()).isEqualByComparingTo("2000");
        assertThat(kpi(report, "charges").value()).isEqualByComparingTo("24");
        assertThat(kpi(report, "net").value()).isEqualByComparingTo("1976");
        assertThat(kpi(report, "charge-rate").value()).isEqualByComparingTo("1.2");
        assertThat(kpi(report, "waiting").value()).isEqualByComparingTo("976");
    }

    @Test
    void walletLeavesOutUnfinishedTopUpsAndReversedPayments() {
        wallet(90001, COMMUNITY, 700, 200);
        wallet(90002, OTHER_COMMUNITY, 5000, 0);
        records.add("community_wallet_credit_lines", "wallet_id", 90001, "approved_by", 1, "approved_amount", 500,
                "interest_rate_pct", 0, "repayment_days", 90, "drawn_amount", 120, "status", "ACTIVE",
                "approved_at", OffsetDateTime.now());
        move(90001, COMMUNITY, "TOPUP", "CREDIT", 1000, "COMPLETED");
        move(90001, COMMUNITY, "TOPUP", "CREDIT", 600, "PENDING");
        move(90001, COMMUNITY, "MAINTENANCE_PAYMENT", "DEBIT", 300, "COMPLETED");
        move(90001, COMMUNITY, "AMENITY_BOOKING", "DEBIT", 150, "REVERSED");
        move(90001, COMMUNITY, "REFUND", "CREDIT", 150, "COMPLETED");
        move(90002, OTHER_COMMUNITY, "TOPUP", "CREDIT", 5000, "COMPLETED");
        AnalyticsReport report = report("wallet");

        assertThat(kpi(report, "held").value()).isEqualByComparingTo("700");
        assertThat(kpi(report, "maintenance").value()).isEqualByComparingTo("200");
        assertThat(kpi(report, "residents").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "credit").value()).isEqualByComparingTo("120");
        assertThat(kpi(report, "top-ups").value()).isEqualByComparingTo("1000");
        assertThat(kpi(report, "used").value()).isEqualByComparingTo("300");
    }

    private void settlement(long community, int gross, Integer charge, Integer tax, int net, String status) {
        records.add("pg_settlement", "community_id", community, "settlement_date", TODAY.minusDays(1), "gross_amount", gross,
                "mdr_amount", charge, "gst_on_mdr", tax, "net_amount", net, "status", status, "created_at", LocalDateTime.now());
    }

    private void wallet(long id, long community, int balance, int maintenance) {
        OffsetDateTime now = OffsetDateTime.now();
        records.add("community_resident_wallets", "id", id, "resident_id", USER, "community_id", community, "balance", balance,
                "maintenance_balance", maintenance, "credit_limit", 500, "currency", "INR", "status", "ACTIVE",
                "created_at", now, "updated_at", now);
    }

    private void move(long wallet, long community, String type, String direction, int amount, String status) {
        OffsetDateTime at = OffsetDateTime.now().minusDays(2);
        records.add("community_wallet_transactions", "wallet_id", wallet, "community_id", community, "txn_type", type,
                "direction", direction, "amount", amount, "balance_after", 0, "status", status, "initiated_at", at,
                "completed_at", "PENDING".equals(status) ? null : at);
    }
}
