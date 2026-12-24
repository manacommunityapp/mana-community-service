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

import static com.manacommunity.api.analytics.hub.provider.MoneyRecords.amount;
import static org.assertj.core.api.Assertions.assertThat;

class MyMoneyAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final long OTHER_PERSON = 9102L;

    private MoneyRecords records;
    private int next;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new MyMoneyAnalyticsProvider(sql);
    }

    @BeforeEach
    void allowPartialRecords() {
        createBudgetTable();
        ignoreForeignKeys();
        records = new MoneyRecords(jdbc);
    }

    @Test
    void duesAreThePersonsOwnBills() {
        records.bill(90001, COMMUNITY, USER, 1000, "PARTIAL", 5, -1);
        // Someone else may pay the bill.
        records.payment(COMMUNITY, OTHER_PERSON, "MAINTENANCE_BILL", 90001, "CASHFREE", "PARTIALLY_REFUNDED", 400, 100, 2);
        records.bill(90002, COMMUNITY, USER, 500, "PAID", 6, 4);
        records.bill(90003, COMMUNITY, USER, 700, "CANCELLED", 6, -1);
        records.bill(90004, COMMUNITY, USER, 200, "UNPAID", 1, 9);
        records.bill(90005, COMMUNITY, OTHER_PERSON, 9000, "UNPAID", 5, -1);
        AnalyticsReport report = report("dues");

        assertThat(kpi(report, "owed").value()).isEqualByComparingTo("900");
        assertThat(kpi(report, "overdue").value()).isEqualByComparingTo("700");
        assertThat(kpi(report, "billed").value()).isEqualByComparingTo("1700");
        assertThat(kpi(report, "paid").value()).isEqualByComparingTo("800");
        assertThat(report.tables().get(0).rows()).extracting(row -> row.get("bill")).containsExactly("AT-90001", "AT-90004");
    }

    @Test
    void paymentsAreThePersonsOwnLessRefunds() {
        records.payment(COMMUNITY, USER, "MAINTENANCE_BILL", 1, "CASHFREE", "SUCCESS", 1000, 0, 2);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 2, "CASHFREE", "REFUNDED", 300, 300, 3);
        records.payment(COMMUNITY, USER, "EVENT_REGISTRATION", 3, "CASHFREE", "VOIDED", 600, 0, 3);
        records.payment(COMMUNITY, USER, "MAINTENANCE_BILL", 4, "MANUAL", "SUCCESS", 800, 0, 3);
        records.payment(COMMUNITY, OTHER_PERSON, "MAINTENANCE_BILL", 5, "CASHFREE", "SUCCESS", 9000, 0, 2);
        AnalyticsReport report = report("payments");

        assertThat(kpi(report, "paid").value()).isEqualByComparingTo("1300");
        assertThat(kpi(report, "refunded").value()).isEqualByComparingTo("300");
        assertThat(kpi(report, "net").value()).isEqualByComparingTo("1000");
        assertThat(kpi(report, "count").value()).isEqualByComparingTo("2");
    }

    @Test
    void transfersAreNeitherIncomeNorSpending() {
        entry(USER, "INCOME", 5000, null, "Salary", TODAY.minusDays(3));
        entry(USER, "EXPENSE", 1200, "food", "Food", TODAY.minusDays(2));
        entry(USER, "EXPENSE", 300, null, null, TODAY);
        entry(USER, "TRANSFER", 2000, null, null, TODAY);
        entry(USER, "EXPENSE", 100, "food", "Food", TODAY.minusDays(35));
        entry(OTHER_PERSON, "EXPENSE", 9000, "food", "Food", TODAY);
        AnalyticsReport report = report("spending");

        assertThat(kpi(report, "income").value()).isEqualByComparingTo("5000");
        assertThat(kpi(report, "spent").value()).isEqualByComparingTo("1500");
        assertThat(kpi(report, "spent").previous()).isEqualByComparingTo("100");
        assertThat(kpi(report, "left").value()).isEqualByComparingTo("3500");
        assertThat(kpi(report, "saved").value()).isEqualByComparingTo("70");
        assertThat(report.tables().get(0).rows()).extracting(row -> row.get("category")).containsExactly("Food", "General");
    }

    @Test
    void budgetsCoverTheMonthThePeriodEndsIn() {
        LocalDateTime now = LocalDateTime.now();
        records.add("personal_finance_categories", "id", "at-food", "name", "Food", "icon", "i", "color", "c",
                "type", "EXPENSE", "created_at", now);
        budget(USER, "at-food", 1000, "2026-02");
        budget(USER, "at-travel", 1000, "2026-02");
        budget(USER, "at-food", 4000, "2026-03");
        budget(OTHER_PERSON, "at-food", 9000, "2026-02");
        entry(USER, "EXPENSE", 1100, "at-food", "Food", LocalDate.of(2026, 2, 1));
        entry(USER, "EXPENSE", 850, "at-travel", "Travel", LocalDate.of(2026, 2, 28));
        entry(USER, "EXPENSE", 50, "at-food", "Food", LocalDate.of(2026, 3, 1));
        entry(USER, "EXPENSE", 70, "at-other", "Other", LocalDate.of(2026, 2, 5));
        entry(OTHER_PERSON, "EXPENSE", 500, "at-food", "Food", LocalDate.of(2026, 2, 5));
        AnalyticsReport report = report("budgets",
                new AnalyticsQuery(COMMUNITY, USER, LocalDate.of(2026, 1, 20), LocalDate.of(2026, 2, 10)));

        assertThat(kpi(report, "budget").value()).isEqualByComparingTo("2000");
        assertThat(kpi(report, "spent").value()).isEqualByComparingTo("1950");
        assertThat(kpi(report, "used").value()).isEqualByComparingTo("97.5");
        assertThat(report.attention()).extracting(AnalyticsReport.Attention::key).containsExactlyInAnyOrder("over", "close");
        assertThat(report.tables().get(0).rows()).hasSize(2);
        assertThat(report.tables().get(0).rows().get(0).get("category")).isEqualTo("Food");
    }

    @Test
    void commitmentsLeaveOutPaidBillsAndClosedInstalments() {
        bill(USER, 400, -2, false);
        bill(USER, 900, -2, true);
        bill(OTHER_PERSON, 7000, -2, false);
        instalment(USER, 500, 4, "ACTIVE");
        instalment(USER, 600, 0, "COMPLETED");
        instalment(OTHER_PERSON, 700, 3, "ACTIVE");
        records.add("personal_finance_goals", "id", "at-g1", "user_id", USER, "name", "Trip", "target_amount", 1000,
                "current_amount", 250);
        records.add("personal_finance_goals", "id", "at-g2", "user_id", OTHER_PERSON, "name", "Car", "target_amount", 1000,
                "current_amount", 800);
        AnalyticsReport report = report("commitments");

        assertThat(kpi(report, "bills").value()).isEqualByComparingTo("400");
        assertThat(kpi(report, "instalments").value()).isEqualByComparingTo("500");
        assertThat(kpi(report, "instalments-left").value()).isEqualByComparingTo("2000");
        assertThat(kpi(report, "saved").value()).isEqualByComparingTo("250");
        assertThat(report.tables().get(0).rows()).extracting(row -> row.get("kind")).containsExactly("Bill", "Instalment");
        assertThat(amount(report.tables().get(1).rows().get(0).get("progress"))).isEqualByComparingTo("25");
    }

    @Test
    void splitsShowBothSides() {
        split(90001, USER);
        share(90001, USER, 100, "PAID");
        share(90001, OTHER_PERSON, 150, "PENDING");
        share(90001, null, 50, "PENDING");
        split(90002, OTHER_PERSON);
        share(90002, USER, 70, "PENDING");
        share(90002, 9103L, 800, "PENDING");
        groupExpense(90001, USER);
        groupShare(90001, USER, 10, false);
        groupShare(90001, OTHER_PERSON, 20, false);
        groupShare(90001, 9103L, 25, true);
        groupExpense(90002, OTHER_PERSON);
        groupShare(90002, USER, 30, false);
        groupShare(90002, 9103L, 900, false);
        AnalyticsReport report = report("splits");

        assertThat(kpi(report, "owe").value()).isEqualByComparingTo("70");
        assertThat(kpi(report, "owed").value()).isEqualByComparingTo("200");
        assertThat(kpi(report, "group-owe").value()).isEqualByComparingTo("30");
        assertThat(kpi(report, "group-owed").value()).isEqualByComparingTo("20");
        assertThat(report.tables().get(0).rows()).hasSize(2);
    }

    /** MONTH is a reserved word in H2, so the budget table is missing from the test database without this. */
    private void createBudgetTable() {
        jdbc.execute("SET NON_KEYWORDS VALUE, MONTH");
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS manacommunity.personal_finance_budgets (id VARCHAR(64) PRIMARY KEY,
                    user_id BIGINT NOT NULL, category_id VARCHAR(64) NOT NULL, period VARCHAR(20) NOT NULL,
                    limit_amount NUMERIC(15, 2) NOT NULL, alert_threshold INT NOT NULL, month VARCHAR(10) NOT NULL,
                    created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP)""");
    }

    private void entry(long person, String type, int amount, String categoryId, String category, LocalDate date) {
        records.add("personal_finance_transactions", "id", "at-" + next++, "user_id", person, "type", type, "amount", amount,
                "currency", "₹", "category_id", categoryId, "category_name", category, "account_id", "a", "description", "Entry",
                "transaction_date", date, "is_mana_projection", false, "created_at", LocalDateTime.now());
    }

    private void budget(long person, String category, int limit, String month) {
        records.add("personal_finance_budgets", "id", "at-" + next++, "user_id", person, "category_id", category, "period", "MONTHLY",
                "limit_amount", limit, "alert_threshold", 80, "month", month, "created_at", LocalDateTime.now());
    }

    private void bill(long person, int amount, int dueInDays, boolean paid) {
        records.add("personal_finance_bills", "id", "at-" + next++, "user_id", person, "name", "Phone", "amount", amount,
                "due_date", TODAY.plusDays(dueInDays), "is_paid", paid, "reminder_days_before", 3, "created_at", LocalDateTime.now());
    }

    private void instalment(long person, int monthly, int left, String status) {
        records.add("personal_finance_installments", "id", "at-" + next++, "user_id", person, "name", "Fridge",
                "total_amount", monthly * 10, "monthly_emi", monthly, "total_tenor_months", 10, "remaining_tenor_months", left,
                "start_date", TODAY.minusMonths(5), "next_due_date", TODAY.plusDays(5), "status", status);
    }

    private void split(long id, long creator) {
        records.add("split_bill", "id", id, "community_id", COMMUNITY, "created_by", creator, "creator_name", "Someone",
                "title", "Dinner", "total_amount", 1000, "split_type", "EQUAL", "category", "FOOD", "created_at", LocalDateTime.now());
    }

    private void share(long split, Long person, int amount, String status) {
        records.add("split_bill_member", "split_id", split, "member_user_id", person, "name", "Someone", "share_amount", amount,
                "status", status);
    }

    private void groupExpense(long id, long payer) {
        records.add("group_expenses", "id", id, "group_id", 1, "paid_by", payer, "amount", 1000, "description", "Lunch");
    }

    private void groupShare(long expense, long person, int amount, boolean settled) {
        records.add("group_expense_splits", "expense_id", expense, "member_id", person, "amount_owed", amount, "is_settled", settled);
    }
}
