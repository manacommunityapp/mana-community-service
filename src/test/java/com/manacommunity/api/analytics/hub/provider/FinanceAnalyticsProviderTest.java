package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import static com.manacommunity.api.analytics.hub.provider.MoneyRecords.amount;
import static org.assertj.core.api.Assertions.assertThat;

class FinanceAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final long NEIGHBOUR = 9102L;
    private static final String BILL = "MAINTENANCE_BILL";

    private MoneyRecords records;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new FinanceAnalyticsProvider(sql);
    }

    @BeforeEach
    void allowPartialRecords() {
        ignoreForeignKeys();
        records = new MoneyRecords(jdbc);
    }

    private void bills() {
        records.resident(USER, "A", "T9");
        records.resident(NEIGHBOUR, " ", "T1");
        records.bill(90001, COMMUNITY, USER, 1000, "PARTIAL", 20, -5);
        records.payment(COMMUNITY, USER, BILL, 90001, "CASHFREE", "PARTIALLY_REFUNDED", 300, 100, 10);
        records.payment(COMMUNITY, USER, BILL, 90001, "CASHFREE", "FAILED", 700, 0, 10);
        records.bill(90002, COMMUNITY, NEIGHBOUR, 2000, "PAID", 15, -3);
        records.payment(COMMUNITY, NEIGHBOUR, BILL, 90002, "UPI_DIRECT", "SUCCESS", 2000, 0, 15);
        // Paid by cheque: there is no payment order.
        records.bill(90003, COMMUNITY, USER, 500, "PAID", 12, -1);
        records.bill(90004, COMMUNITY, USER, 700, "CANCELLED", 12, -1);
        // Paid and then refunded in full: the bill keeps its paid status.
        records.bill(90005, COMMUNITY, USER, 400, "PAID", 12, -1);
        records.payment(COMMUNITY, USER, BILL, 90005, "CASHFREE", "REFUNDED", 400, 400, 12);
        records.bill(90006, COMMUNITY, NEIGHBOUR, 600, "OVERDUE", 110, -95);
        records.bill(90007, COMMUNITY, USER, 50, "UNPAID", 1, 10);
        records.add("maintenance_late_fee", "community_id", COMMUNITY, "source_invoice_id", 90001, "fee_invoice_id", 90007,
                "resident_id", USER, "amount", 50, "assessed_on", TODAY, "status", "ASSESSED");
        records.bill(90008, OTHER_COMMUNITY, USER, 9000, "UNPAID", 5, -2);
        records.bill(90009, OTHER_COMMUNITY, USER, 8000, "PAID", 5, -2);
        records.payment(OTHER_COMMUNITY, USER, BILL, 90009, "CASHFREE", "SUCCESS", 8000, 0, 5);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 1, "CASHFREE", "SUCCESS", 5000, 0, 5);
    }

    @Test
    void billingLeavesOutCancelledBillsRefundsAndOtherSocieties() {
        bills();
        AnalyticsReport report = report("overview");

        assertThat(kpi(report, "billed").value()).isEqualByComparingTo("3950");
        assertThat(kpi(report, "collected").value()).isEqualByComparingTo("2700");
        assertThat(kpi(report, "settled").value()).isEqualByComparingTo("78.5");
        assertThat(kpi(report, "owed").value()).isEqualByComparingTo("1450");
        assertThat(kpi(report, "overdue").value()).isEqualByComparingTo("1400");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L);
        assertThat(report.charts().get(1).points()).extracting(AnalyticsReport.Point::label)
                .containsExactly("Maintenance", "Late fee");
    }

    @Test
    void duesAreTotalsOfABlock() {
        bills();
        AnalyticsReport report = report("dues");

        assertThat(kpi(report, "overdue-bills").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "accounts").value()).isEqualByComparingTo("2");
        assertThat(report.charts().get(0).points()).extracting(AnalyticsReport.Point::label)
                .containsExactly("Not due yet", "1–30 days late", "Over 90 days late");
        assertThat(report.tables().get(0).rows()).hasSize(2);
        Map<String, Object> first = report.tables().get(0).rows().get(0);
        assertThat(first.get("block")).isEqualTo("A");
        assertThat(amount(first.get("owed"))).isEqualByComparingTo("850");
        assertThat(amount(first.get("overdue"))).isEqualByComparingTo("800");
        assertThat(report.tables().get(0).rows().get(1).get("block")).isEqualTo("T1");
    }

    @Test
    void expensesCountOnceApproved() {
        expense(COMMUNITY, "Plumbing", 1000, "APPROVED", TODAY);
        expense(COMMUNITY, "Lift AMC", 500, "PAID", TODAY.minusDays(2));
        expense(COMMUNITY, "SECURITY", 200, "PAID", TODAY.minusDays(3));
        expense(COMMUNITY, "SECURITY", 80, "PAID", TODAY.minusDays(40));
        expense(COMMUNITY, "SECURITY", 900, "REJECTED", TODAY);
        expense(COMMUNITY, "SECURITY", 300, "PENDING_CHECKER", TODAY);
        expense(OTHER_COMMUNITY, "SECURITY", 7000, "PAID", TODAY);
        AnalyticsReport report = report("expenses");

        assertThat(kpi(report, "spent").value()).isEqualByComparingTo("1700");
        assertThat(kpi(report, "spent").previous()).isEqualByComparingTo("80");
        assertThat(kpi(report, "to-pay").value()).isEqualByComparingTo("1000");
        assertThat(kpi(report, "to-approve").value()).isEqualByComparingTo("300");
        assertThat(report.tables().get(0).rows()).hasSize(2);
        assertThat(amount(report.tables().get(0).rows().get(0).get("amount"))).isEqualByComparingTo("1500");
    }

    @Test
    void budgetCoversTheFinancialYearThePeriodEndsIn() {
        budget(COMMUNITY, "2025-26", "SECURITY", 1000);
        budget(COMMUNITY, "2025-26", "WATER", 1000);
        budget(COMMUNITY, "2026-27", "SECURITY", 5000);
        budget(OTHER_COMMUNITY, "2025-26", "SECURITY", 6000);
        expense(COMMUNITY, "SECURITY", 700, "PAID", LocalDate.of(2025, 4, 1));
        expense(COMMUNITY, "SECURITY", 500, "APPROVED", LocalDate.of(2026, 3, 31));
        expense(COMMUNITY, "SECURITY", 90, "PAID", LocalDate.of(2025, 3, 31));
        expense(COMMUNITY, "SECURITY", 90, "PAID", LocalDate.of(2026, 4, 1));
        expense(COMMUNITY, "SECURITY", 90, "REJECTED", LocalDate.of(2026, 1, 1));
        AnalyticsReport report = report("budget",
                new AnalyticsQuery(COMMUNITY, USER, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31)));

        assertThat(kpi(report, "budget").value()).isEqualByComparingTo("2000");
        assertThat(kpi(report, "spent").value()).isEqualByComparingTo("1200");
        assertThat(kpi(report, "remaining").value()).isEqualByComparingTo("800");
        assertThat(kpi(report, "used").value()).isEqualByComparingTo("60");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::count).containsExactly(1L);
    }

    @Test
    void vendorBillsLeaveOutDraftsAndPaidOnes() {
        vendorBill(COMMUNITY, "Lifts", "PARTIALLY_PAID", 1000, 900, -5);
        vendorBill(COMMUNITY, "Lifts", "RECEIVED", 300, 300, 3);
        vendorBill(COMMUNITY, "Water", "PAID", 400, 0, -5);
        vendorBill(COMMUNITY, "Water", "DRAFT", 500, 500, -5);
        vendorBill(OTHER_COMMUNITY, "Water", "APPROVED", 7000, 7000, -5);
        AnalyticsReport report = report("vendors");

        assertThat(kpi(report, "due").value()).isEqualByComparingTo("1200");
        assertThat(kpi(report, "overdue").value()).isEqualByComparingTo("900");
        assertThat(kpi(report, "bills").value()).isEqualByComparingTo("3");
        assertThat(kpi(report, "billed").value()).isEqualByComparingTo("1700");
        assertThat(report.charts().get(1).points()).extracting(AnalyticsReport.Point::label)
                .containsExactly("Up to 30 days late", "Next 7 days");
        assertThat(report.tables().get(0).rows()).hasSize(1);
    }

    @Test
    void reconciliationCountsThisSocietysStatements() {
        statement(90001, COMMUNITY);
        statement(90002, OTHER_COMMUNITY);
        line(90001, 100, null, "MATCHED_PAYMENT");
        line(90001, 200, null, "MATCHED_INVOICE");
        line(90001, 300, null, "UNMATCHED");
        line(90001, null, 50, "SUSPENSE");
        line(90002, 9000, null, "UNMATCHED");
        AnalyticsReport report = report("reconciliation");

        assertThat(kpi(report, "matched").value()).isEqualByComparingTo("50");
        assertThat(kpi(report, "open").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "money-in").value()).isEqualByComparingTo("300");
        assertThat(kpi(report, "money-out").value()).isEqualByComparingTo("50");
        assertThat(report.tables().get(0).rows()).hasSize(1);
        assertThat(amount(report.tables().get(0).rows().get(0).get("unmatched"))).isEqualByComparingTo("2");
    }

    private void expense(long community, String category, int amount, String status, LocalDate raised) {
        LocalDateTime now = LocalDateTime.now();
        records.add("society_expense", "community_id", community, "category", category, "amount", amount, "status", status,
                "maker_date", raised, "created_at", now, "updated_at", now);
    }

    private void budget(long community, String year, String category, int amount) {
        LocalDateTime now = LocalDateTime.now();
        records.add("budget_allocations", "community_id", community, "financial_year", year, "category", category,
                "allocated_amount", amount, "spent_amount", 0, "created_at", now, "updated_at", now);
    }

    private void vendorBill(long community, String vendor, String status, int payable, int balance, int dueInDays) {
        LocalDateTime now = LocalDateTime.now();
        records.add("society_vendor_bill", "community_id", community, "vendor_name", vendor, "status", status,
                "gross_amount", payable, "net_payable", payable, "balance_due", balance, "bill_date", TODAY.minusDays(10),
                "due_date", TODAY.plusDays(dueInDays), "created_at", now, "updated_at", now);
    }

    private void statement(long id, long community) {
        records.add("brs_session", "id", id, "community_id", community, "bank_account_name", "Main",
                "statement_month", "2026-01", "status", "OPEN", "created_at", LocalDateTime.now());
    }

    private void line(long statement, Integer in, Integer out, String status) {
        records.add("brs_line", "session_id", statement, "value_date", TODAY.minusDays(4), "description", "Line",
                "credit_amount", in, "debit_amount", out, "match_status", status, "created_at", LocalDateTime.now());
    }
}
