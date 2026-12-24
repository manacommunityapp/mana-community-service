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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/**
 * One person's own money: their society bills, payments made in the app, the income and spending they keep in My Money,
 * and shared expenses. Every query is limited to {@code :userId}. The sources overlap (a bill paid in the app may also
 * be written down in My Money), so each has its own page and they are never added together.
 */
@Component
@RequiredArgsConstructor
public class MyMoneyAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "my-money", "My money", "Personal", "Your dues, payments, spending, budgets and shared expenses",
            AnalyticsModule.Scope.PERSONAL,
            List.of(ModuleConstants.MODULE_PERSONAL_FINANCE, ModuleConstants.MODULE_FINANCE_MGMT),
            List.of(),
            List.of(
                    new Page("dues", "My dues", "Your society bills and what you still owe"),
                    new Page("payments", "My payments", "What you paid in the app and what came back"),
                    new Page("spending", "Spending", "Your income and spending by category"),
                    new Page("budgets", "Budgets", "Your monthly budgets against what you spent"),
                    new Page("commitments", "Commitments and goals", "Bills, instalments and savings goals you track"),
                    new Page("splits", "Shared expenses", "What you owe others and what they owe you")));

    private static final String BILLS = " FROM (SELECT i.id, i.invoice_number, i.status, i.due_date, i.generated_at, i.total_amount,"
            + " CASE WHEN i.status = 'PAID' THEN 0 ELSE GREATEST(i.total_amount - COALESCE(r.net, 0), 0) END AS owed"
            + " FROM manacommunity.invoice i LEFT JOIN (SELECT p.reference_id AS bill_id, SUM(p.amount - p.refunded_amount) AS net"
            + " FROM manacommunity.payment_order p JOIN manacommunity.invoice m ON m.id = p.reference_id AND m.resident_id = :userId"
            + " WHERE p.reference_type = 'MAINTENANCE_BILL' AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')"
            + " GROUP BY p.reference_id) r ON r.bill_id = i.id"
            + " WHERE i.resident_id = :userId AND i.status <> 'CANCELLED') b WHERE 1 = 1 ";
    private static final String BILLED = BILLS + "AND b.generated_at >= :from AND b.generated_at < :to ";
    private static final String OWED = BILLS + "AND b.owed > 0 ";

    /**
     * Payments the person made in the app. One typed in by the office may carry the office's own account as the payer,
     * so those are left out; what they paid off still shows on the dues page.
     */
    private static final String PAID = " FROM manacommunity.payment_order p WHERE p.payer_user_id = :userId"
            + " AND p.gateway <> 'MANUAL' AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED', 'REFUNDED', 'REFUND_PENDING') ";
    private static final String PAID_IN_PERIOD = PAID + "AND p.created_at >= :from AND p.created_at < :to ";

    private static final String ENTRIES = " FROM manacommunity.personal_finance_transactions t WHERE t.user_id = :userId"
            + " AND t.transaction_date >= :from AND t.transaction_date < :to ";
    private static final String INCOME = ENTRIES + "AND UPPER(t.type) = 'INCOME' ";
    private static final String SPENT = ENTRIES + "AND UPPER(t.type) = 'EXPENSE' ";

    private static final String UNPAID = " FROM manacommunity.personal_finance_bills b WHERE b.user_id = :userId AND b.is_paid = FALSE ";
    private static final String INSTALMENTS = " FROM manacommunity.personal_finance_installments n WHERE n.user_id = :userId"
            + " AND n.status = 'ACTIVE' ";
    private static final String GOALS = " FROM manacommunity.personal_finance_goals g WHERE g.user_id = :userId ";

    private static final String I_OWE = " FROM manacommunity.split_bill_member m JOIN manacommunity.split_bill s ON s.id = m.split_id"
            + " WHERE m.member_user_id = :userId AND s.created_by <> :userId AND m.status = 'PENDING' ";
    private static final String OWED_TO_ME = " FROM manacommunity.split_bill_member m JOIN manacommunity.split_bill s ON s.id = m.split_id"
            + " WHERE s.created_by = :userId AND (m.member_user_id IS NULL OR m.member_user_id <> :userId) AND m.status = 'PENDING' ";
    private static final String GROUP_I_OWE = " FROM manacommunity.group_expense_splits x JOIN manacommunity.group_expenses e"
            + " ON e.id = x.expense_id WHERE x.member_id = :userId AND e.paid_by <> :userId AND x.is_settled = FALSE ";
    private static final String GROUP_OWED_TO_ME = " FROM manacommunity.group_expense_splits x JOIN manacommunity.group_expenses e"
            + " ON e.id = x.expense_id WHERE e.paid_by = :userId AND x.member_id <> :userId AND x.is_settled = FALSE ";

    private static final String DUES_LINK = "/finance/maintenance";
    private static final String MONEY_LINK = "/my-money";
    private static final String SPLIT_LINK = "/split-bill";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "dues" -> dues(query, report);
            case "payments" -> payments(query, report);
            case "spending" -> spending(query, report);
            case "budgets" -> budgets(query, report);
            case "commitments" -> commitments(query, report);
            case "splits" -> splits(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void dues(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("owed", "You owe now", Unit.CURRENCY, sql.number(query, "SELECT COALESCE(SUM(b.owed), 0)" + OWED), DUES_LINK)
                .kpi("overdue", "Of that, overdue", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(b.owed), 0)" + OWED + "AND b.due_date < CURRENT_DATE"), DUES_LINK)
                .kpi("billed", "Billed to you", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(b.total_amount), 0)" + BILLED), Better.NEITHER, DUES_LINK)
                .kpi("paid", "Paid so far on these bills", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(b.total_amount - b.owed), 0)" + BILLED), Better.UP, DUES_LINK)
                .attention("overdue-bills", "Overdue bills",
                        sql.number(query, "SELECT COUNT(*)" + OWED + "AND b.due_date < CURRENT_DATE"), Severity.CRITICAL, DUES_LINK)
                .chart("trend", "Billed to you", ChartType.BAR, Unit.CURRENCY, List.of("Billed", "Still owed"),
                        sql.trend(query,
                                "SELECT CAST(b.generated_at AS DATE), SUM(b.total_amount)" + BILLED + "GROUP BY CAST(b.generated_at AS DATE)",
                                "SELECT CAST(b.generated_at AS DATE), SUM(b.owed)" + BILLED + "GROUP BY CAST(b.generated_at AS DATE)"))
                .table("open-bills", "Bills to pay",
                        List.of(Column.text("bill", "Bill"), Column.text("due", "Due"), new Column("total", "Total", Unit.CURRENCY),
                                new Column("owed", "Still owed", Unit.CURRENCY)),
                        sql.rows(query, "SELECT b.invoice_number AS bill, CAST(b.due_date AS VARCHAR) AS due, b.total_amount AS total,"
                                + " b.owed AS owed" + OWED + "ORDER BY b.due_date LIMIT 50"))
                .note("Bills addressed to your own account. A bill sent to someone else in your home is not shown.");
    }

    private void payments(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("paid", "Paid", Unit.CURRENCY, sql.change(query, "SELECT COALESCE(SUM(p.amount), 0)" + PAID_IN_PERIOD), Better.NEITHER, "/payments")
                .kpi("refunded", "Refunded to you", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.refunded_amount), 0)" + PAID_IN_PERIOD), Better.NEITHER, "/payments")
                .kpi("net", "Paid less refunds", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.amount - p.refunded_amount), 0)" + PAID_IN_PERIOD), Better.NEITHER, null)
                .kpi("count", "Payments", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + PAID_IN_PERIOD), Better.NEITHER, "/payments")
                .attention("refunds", "Refunds on their way to you",
                        sql.number(query, "SELECT COUNT(*)" + PAID + "AND p.status = 'REFUND_PENDING'"), Severity.INFO, "/payments")
                .chart("trend", "Paid less refunds", ChartType.LINE, Unit.CURRENCY, "Paid",
                        sql.trend(query, "SELECT CAST(p.created_at AS DATE), SUM(p.amount - p.refunded_amount)" + PAID_IN_PERIOD
                                + "GROUP BY CAST(p.created_at AS DATE)"))
                .chart("modules", "What you paid for", ChartType.BAR, Unit.CURRENCY, "Paid less refunds",
                        sql.points(query, "SELECT p.reference_type, SUM(p.amount - p.refunded_amount)" + PAID_IN_PERIOD
                                + "GROUP BY p.reference_type ORDER BY 2 DESC"))
                .note("Payments made in the app, including society bills. Wallet top-ups and payments taken at the society office are"
                        + " not included.");
    }

    private void spending(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change income = sql.change(query, "SELECT COALESCE(SUM(t.amount), 0)" + INCOME);
        AnalyticsSql.Change spent = sql.change(query, "SELECT COALESCE(SUM(t.amount), 0)" + SPENT);
        AnalyticsSql.Change left = new AnalyticsSql.Change(income.current().subtract(spent.current()),
                income.previous().subtract(spent.previous()));
        report.kpi("income", "Income", Unit.CURRENCY, income, Better.UP, MONEY_LINK)
                .kpi("spent", "Spent", Unit.CURRENCY, spent, Better.DOWN, MONEY_LINK)
                .kpi("left", "Left over", Unit.CURRENCY, left, Better.UP, MONEY_LINK)
                .kpi("saved", "Share of income left", Unit.PERCENT, AnalyticsSql.percent(left, income), Better.UP, null)
                .chart("trend", "Income and spending", ChartType.LINE, Unit.CURRENCY, List.of("Income", "Spent"),
                        sql.trend(query, "SELECT t.transaction_date, SUM(t.amount)" + INCOME + "GROUP BY t.transaction_date",
                                "SELECT t.transaction_date, SUM(t.amount)" + SPENT + "GROUP BY t.transaction_date"))
                .chart("categories", "Spent by category", ChartType.BAR, Unit.CURRENCY, "Spent",
                        sql.points(query, "SELECT COALESCE(t.category_name, 'General'), SUM(t.amount)" + SPENT
                                + "GROUP BY COALESCE(t.category_name, 'General') ORDER BY 2 DESC LIMIT 15"))
                .table("category-detail", "Spent by category",
                        List.of(Column.text("category", "Category"), new Column("entries", "Entries", Unit.COUNT),
                                new Column("amount", "Spent", Unit.CURRENCY)),
                        sql.rows(query, "SELECT COALESCE(t.category_name, 'General') AS category, COUNT(*) AS entries, SUM(t.amount) AS amount"
                                + SPENT + "GROUP BY COALESCE(t.category_name, 'General') ORDER BY SUM(t.amount) DESC LIMIT 100"))
                .note("Only what is entered in My Money. Transfers between your own accounts are not counted as income or spending.");
    }

    private void budgets(AnalyticsQuery query, AnalyticsReport.Builder report) {
        YearMonth month = YearMonth.from(query.to());
        AnalyticsQuery wholeMonth = new AnalyticsQuery(query.communityId(), query.userId(), month.atDay(1), month.atEndOfMonth());
        String budgets = " FROM (SELECT b.id, b.category_id, b.limit_amount, b.alert_threshold, COALESCE((SELECT SUM(t.amount)"
                + SPENT + "AND t.category_id = b.category_id), 0) AS spent"
                + " FROM manacommunity.personal_finance_budgets b WHERE b.user_id = :userId"
                + " AND b.month = TO_CHAR(CAST(:from AS TIMESTAMP), 'YYYY-MM')) v ";
        BigDecimal planned = sql.number(wholeMonth, "SELECT COALESCE(SUM(v.limit_amount), 0)" + budgets);
        BigDecimal spent = sql.number(wholeMonth, "SELECT COALESCE(SUM(v.spent), 0)" + budgets);
        String name = "COALESCE(c.name, 'Category')";
        String named = budgets + "LEFT JOIN manacommunity.personal_finance_categories c ON c.id = v.category_id"
                + " AND (c.user_id IS NULL OR c.user_id = :userId) ";
        report.kpi("budget", "Budget for the month", Unit.CURRENCY, planned, MONEY_LINK)
                .kpi("spent", "Spent against it", Unit.CURRENCY, spent, MONEY_LINK)
                .kpi("used", "Budget used", Unit.PERCENT, AnalyticsSql.percent(spent, planned), MONEY_LINK)
                .attention("over", "Budgets overspent",
                        sql.number(wholeMonth, "SELECT COUNT(*)" + budgets + "WHERE v.spent > v.limit_amount"), Severity.WARNING, MONEY_LINK)
                .attention("close", "Budgets close to their limit",
                        sql.number(wholeMonth, "SELECT COUNT(*)" + budgets + "WHERE v.spent <= v.limit_amount"
                                + " AND v.spent * 100 >= v.limit_amount * v.alert_threshold"), Severity.INFO, MONEY_LINK)
                .chart("categories", "Budget and spending", ChartType.BAR, Unit.CURRENCY, List.of("Budget", "Spent"),
                        sql.points(wholeMonth, "SELECT " + name + ", v.limit_amount, v.spent" + named + "ORDER BY v.limit_amount DESC LIMIT 20"))
                .table("budget-detail", "Budgets",
                        List.of(Column.text("category", "Category"), new Column("budget", "Budget", Unit.CURRENCY),
                                new Column("spent", "Spent", Unit.CURRENCY), new Column("remaining", "Left", Unit.CURRENCY)),
                        sql.rows(wholeMonth, "SELECT " + name + " AS category, v.limit_amount AS budget, v.spent AS spent,"
                                + " v.limit_amount - v.spent AS remaining" + named + "ORDER BY v.limit_amount - v.spent LIMIT 100"))
                .note("Covers the whole of " + month + ", the month the chosen period ends in. Spending in categories without a budget"
                        + " is on the spending page.");
    }

    private void commitments(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("bills", "Unpaid bills you track", Unit.CURRENCY, sql.number(query, "SELECT COALESCE(SUM(b.amount), 0)" + UNPAID), MONEY_LINK)
                .kpi("instalments", "Instalments each month", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(n.monthly_emi), 0)" + INSTALMENTS), MONEY_LINK)
                .kpi("instalments-left", "Instalments still to pay", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(n.monthly_emi * n.remaining_tenor_months), 0)" + INSTALMENTS), MONEY_LINK)
                .kpi("saved", "Saved towards goals", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(g.current_amount), 0)" + GOALS), MONEY_LINK)
                .attention("overdue", "Tracked bills past their due date",
                        sql.number(query, "SELECT COUNT(*)" + UNPAID + "AND b.due_date < CURRENT_DATE"), Severity.WARNING, MONEY_LINK)
                .table("upcoming", "Next to pay",
                        List.of(Column.text("name", "Name"), Column.text("kind", "Kind"), Column.text("due", "Due"),
                                new Column("amount", "Amount", Unit.CURRENCY)),
                        sql.rows(query, "SELECT z.name AS name, z.kind AS kind, CAST(z.due_date AS VARCHAR) AS due, z.amount AS amount FROM ("
                                + "SELECT b.name, 'Bill' AS kind, b.due_date, b.amount" + UNPAID
                                + "UNION ALL SELECT n.name, 'Instalment', n.next_due_date, n.monthly_emi" + INSTALMENTS
                                + "AND n.next_due_date IS NOT NULL) z ORDER BY z.due_date LIMIT 50"))
                .table("goals", "Savings goals",
                        List.of(Column.text("name", "Goal"), new Column("target", "Target", Unit.CURRENCY),
                                new Column("saved", "Saved", Unit.CURRENCY), new Column("progress", "Reached", Unit.PERCENT)),
                        sql.rows(query, "SELECT g.name AS name, g.target_amount AS target, COALESCE(g.current_amount, 0) AS saved,"
                                + " ROUND(COALESCE(g.current_amount, 0) * 100 / NULLIF(g.target_amount, 0), 1) AS progress" + GOALS
                                + "ORDER BY g.target_date LIMIT 50"))
                .note("Bills, instalments and goals you entered yourself in My Money, as they stand today. Society bills are on the"
                        + " dues page.");
    }

    private void splits(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("owe", "You owe on split bills", Unit.CURRENCY, sql.number(query, "SELECT COALESCE(SUM(m.share_amount), 0)" + I_OWE), SPLIT_LINK)
                .kpi("owed", "Owed to you on split bills", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(m.share_amount), 0)" + OWED_TO_ME), SPLIT_LINK)
                .kpi("group-owe", "You owe in groups", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(x.amount_owed), 0)" + GROUP_I_OWE), null)
                .kpi("group-owed", "Owed to you in groups", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(x.amount_owed), 0)" + GROUP_OWED_TO_ME), null)
                .attention("to-pay", "Shares you have not paid", sql.number(query, "SELECT COUNT(*)" + I_OWE), Severity.WARNING, SPLIT_LINK)
                .chart("categories", "Your share of split bills", ChartType.BAR, Unit.CURRENCY, "Your share",
                        sql.points(query, "SELECT s.category, SUM(m.share_amount) FROM manacommunity.split_bill_member m"
                                + " JOIN manacommunity.split_bill s ON s.id = m.split_id WHERE m.member_user_id = :userId"
                                + " AND s.created_at >= :from AND s.created_at < :to GROUP BY s.category ORDER BY 2 DESC"))
                .table("open", "Split bills not settled",
                        List.of(Column.text("title", "Split"), Column.text("day", "Created"), new Column("owe", "You owe", Unit.CURRENCY),
                                new Column("owed", "Owed to you", Unit.CURRENCY)),
                        sql.rows(query, "SELECT z.title AS title, CAST(z.made_on AS VARCHAR) AS \"day\", SUM(z.i_owe) AS owe, SUM(z.to_me) AS owed"
                                + " FROM (SELECT s.id, s.title, CAST(s.created_at AS DATE) AS made_on, m.share_amount AS i_owe, 0 AS to_me" + I_OWE
                                + "UNION ALL SELECT s.id, s.title, CAST(s.created_at AS DATE), 0, m.share_amount" + OWED_TO_ME
                                + ") z GROUP BY z.id, z.title, z.made_on ORDER BY z.made_on LIMIT 50"))
                .note("A share stays owed until the person who created the split marks it received. Amounts owed are as they stand"
                        + " today. Shared trip costs are kept with the trip and are not included.");
    }
}
