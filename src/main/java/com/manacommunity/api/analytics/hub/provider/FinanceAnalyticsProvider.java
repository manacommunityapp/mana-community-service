package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsModule;
import com.manacommunity.api.analytics.hub.AnalyticsModule.Page;
import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsQuery;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Better;
import com.manacommunity.api.analytics.hub.AnalyticsReport.ChartType;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Column;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Point;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Severity;
import com.manacommunity.api.analytics.hub.AnalyticsReport.Unit;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.model.ExpenseCategory;
import com.manacommunity.api.service.BudgetService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The society's own money. Bills are {@code invoice} rows and what was paid on them {@code payment_order} rows, as in
 * the dues and ageing screens; spending is {@code society_expense}, as in the budget report; amounts owed to vendors
 * are {@code society_vendor_bill}. The ledgers record the same money again, so nothing here is added to them.
 */
@Component
@RequiredArgsConstructor
public class FinanceAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "finance", "Society finance", "Finance", "Bills, dues, spending, budget, vendor bills and bank matching",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_FINANCE_MGMT),
            List.of(PermissionConstants.VIEW_FINANCE),
            List.of(
                    new Page("overview", "Billing", "What was billed to residents and what was collected"),
                    new Page("dues", "Dues", "What is still owed, for how long and in which blocks"),
                    new Page("expenses", "Expenses", "What the society spent and on what"),
                    new Page("budget", "Budget", "Budget against spending for the financial year"),
                    new Page("vendors", "Vendor bills", "What the society owes its vendors"),
                    new Page("reconciliation", "Reconciliation", "Bank statement lines and payments still to be matched")));

    /** What was paid on each bill, less refunds. */
    private static final String PAID_ON_BILLS = "(SELECT p.reference_id AS bill_id, SUM(p.amount - p.refunded_amount) AS net"
            + " FROM manacommunity.payment_order p WHERE p.community_id = :communityId"
            + " AND p.reference_type = 'MAINTENANCE_BILL' AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')"
            + " GROUP BY p.reference_id)";
    private static final String BILLED = " FROM manacommunity.invoice i LEFT JOIN " + PAID_ON_BILLS + " r ON r.bill_id = i.id"
            + " WHERE i.community_id = :communityId AND i.status <> 'CANCELLED'"
            + " AND i.generated_at >= :from AND i.generated_at < :to ";
    /** Bills with a balance: the same rule as the ageing report. */
    private static final String OWED = " FROM (SELECT i.resident_id, i.due_date,"
            + " GREATEST(i.total_amount - COALESCE(r.net, 0), 0) AS owed"
            + " FROM manacommunity.invoice i LEFT JOIN " + PAID_ON_BILLS + " r ON r.bill_id = i.id"
            + " WHERE i.community_id = :communityId AND i.status IN ('UNPAID', 'OVERDUE', 'PARTIAL')) d"
            + " WHERE d.owed > 0 ";
    private static final String OVERDUE = OWED + "AND d.due_date < CURRENT_DATE ";
    /**
     * Money received on bills. A cleared cheque, or a wallet payment of a whole bill, marks the bill paid without a
     * payment order, so the second part adds what no order accounts for. Refunded orders still count there as an
     * explanation, so that a refund is not turned back into a collection.
     */
    private static final String COLLECTED = " FROM (SELECT CAST(p.created_at AS DATE) AS paid_on,"
            + " CAST(p.gateway AS VARCHAR) AS method, p.amount - p.refunded_amount AS amount"
            + " FROM manacommunity.payment_order p WHERE p.community_id = :communityId"
            + " AND p.reference_type = 'MAINTENANCE_BILL' AND p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED')"
            + " AND p.created_at >= :from AND p.created_at < :to"
            + " UNION ALL SELECT CAST(i.paid_at AS DATE), 'Cheque or whole bill from wallet',"
            + " i.total_amount - COALESCE(o.taken, 0)"
            + " FROM manacommunity.invoice i LEFT JOIN (SELECT q.reference_id AS bill_id, SUM(q.amount) AS taken"
            + " FROM manacommunity.payment_order q WHERE q.community_id = :communityId"
            + " AND q.reference_type = 'MAINTENANCE_BILL'"
            + " AND q.status IN ('SUCCESS', 'PARTIALLY_REFUNDED', 'REFUNDED', 'REFUND_PENDING')"
            + " GROUP BY q.reference_id) o ON o.bill_id = i.id"
            + " WHERE i.community_id = :communityId AND i.status = 'PAID' AND i.paid_at >= :from AND i.paid_at < :to"
            + " AND i.total_amount > COALESCE(o.taken, 0)) c ";
    private static final String DAYS_LATE_BANDS = " WHEN d.due_date >= CURRENT_DATE THEN 'Not due yet'"
            + " WHEN d.due_date >= CURRENT_DATE - 30 THEN '1–30 days late'"
            + " WHEN d.due_date >= CURRENT_DATE - 60 THEN '31–60 days late'"
            + " WHEN d.due_date >= CURRENT_DATE - 90 THEN '61–90 days late'";
    private static final String BLOCK = "COALESCE(NULLIF(TRIM(u.block), ''), NULLIF(TRIM(u.tower), ''), 'Not set')";

    /** An expense counts on the day it was raised, once approved, as in the budget report. */
    private static final String SPENT_ON = "COALESCE(e.maker_date, CAST(e.created_at AS DATE))";
    private static final String EXPENSES = " FROM manacommunity.society_expense e WHERE e.community_id = :communityId ";
    private static final String SPENT = EXPENSES + "AND e.status IN ('APPROVED', 'PAID') AND " + SPENT_ON + " >= :from AND "
            + SPENT_ON + " < :to ";
    private static final String TO_APPROVE = EXPENSES + "AND e.status IN ('PENDING_MAKER', 'PENDING_CHECKER', 'PENDING_APPROVER') ";

    private static final String VENDOR_BILLS = " FROM manacommunity.society_vendor_bill b WHERE b.community_id = :communityId ";
    private static final String VENDOR_DUE = VENDOR_BILLS + "AND b.balance_due > 0 AND b.status NOT IN ('PAID', 'DRAFT') ";

    private static final String LINES = " FROM manacommunity.brs_line l JOIN manacommunity.brs_session s ON s.id = l.session_id"
            + " WHERE s.community_id = :communityId ";
    private static final String OPEN_LINES = LINES + "AND l.match_status IN ('UNMATCHED', 'SUSPENSE') ";
    private static final String LINES_IN_PERIOD = LINES + "AND l.value_date >= :from AND l.value_date < :to ";

    private static final String BILLING_LINK = "/finance/billing";
    private static final String BOOKS_LINK = "/finance/society-erp";
    private static final String BUDGET_LINK = "/finance/budget";
    private static final String RECONCILIATION_LINK = "/finance/reconciliation";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "dues" -> dues(query, report);
            case "expenses" -> expenses(query, report);
            case "budget" -> budget(query, report);
            case "vendors" -> vendors(query, report);
            case "reconciliation" -> reconciliation(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change billed = sql.change(query, "SELECT COALESCE(SUM(i.total_amount), 0)" + BILLED);
        AnalyticsSql.Change settled = sql.change(query, "SELECT COALESCE(SUM(CASE WHEN i.status = 'PAID' THEN i.total_amount"
                + " ELSE LEAST(COALESCE(r.net, 0), i.total_amount) END), 0)" + BILLED);
        report.kpi("billed", "Billed", Unit.CURRENCY, billed, Better.NEITHER, BILLING_LINK)
                .kpi("collected", "Collected", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(c.amount), 0)" + COLLECTED), Better.UP, BILLING_LINK)
                .kpi("settled", "Paid so far on these bills", Unit.PERCENT, AnalyticsSql.percent(settled, billed), Better.UP, null)
                .kpi("owed", "Owed now", Unit.CURRENCY, sql.number(query, "SELECT COALESCE(SUM(d.owed), 0)" + OWED), BILLING_LINK)
                .kpi("overdue", "Overdue now", Unit.CURRENCY, sql.number(query, "SELECT COALESCE(SUM(d.owed), 0)" + OVERDUE), BILLING_LINK)
                .attention("long-overdue", "Bills more than 90 days late",
                        sql.number(query, "SELECT COUNT(*)" + OWED + "AND d.due_date < CURRENT_DATE - 90"), Severity.CRITICAL, BILLING_LINK)
                .chart("trend", "Billed and collected", ChartType.LINE, Unit.CURRENCY, List.of("Billed", "Collected"),
                        sql.trend(query,
                                "SELECT CAST(i.generated_at AS DATE), SUM(i.total_amount)" + BILLED + "GROUP BY CAST(i.generated_at AS DATE)",
                                "SELECT c.paid_on, SUM(c.amount)" + COLLECTED + "GROUP BY c.paid_on"))
                .chart("kinds", "Billed for", ChartType.DONUT, Unit.CURRENCY, "Billed",
                        sql.points(query, "SELECT k.kind, SUM(k.total_amount) FROM (SELECT i.total_amount, CASE"
                                + " WHEN i.expense_id IS NOT NULL THEN 'Share of an expense'"
                                + " WHEN EXISTS (SELECT 1 FROM manacommunity.maintenance_late_fee f WHERE f.fee_invoice_id = i.id)"
                                + " THEN 'Late fee' ELSE 'Maintenance' END AS kind" + BILLED + ") k GROUP BY k.kind ORDER BY 2 DESC"))
                .chart("methods", "How bills were paid", ChartType.BAR, Unit.CURRENCY, "Collected",
                        sql.points(query, "SELECT c.method, SUM(c.amount)" + COLLECTED + "GROUP BY c.method ORDER BY 2 DESC"))
                .note("Billed and collected cover every bill the society sends residents: maintenance, late fees and shares"
                        + " of an expense. Cancelled bills are left out and refunds are taken off.")
                .note("Collected includes advances from residents' wallets used to pay bills, but not wallet top-ups or"
                        + " payments for bookings, events and orders.");
    }

    private void dues(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("owed", "Owed now", Unit.CURRENCY, sql.number(query, "SELECT COALESCE(SUM(d.owed), 0)" + OWED), BILLING_LINK)
                .kpi("overdue", "Overdue now", Unit.CURRENCY, sql.number(query, "SELECT COALESCE(SUM(d.owed), 0)" + OVERDUE), BILLING_LINK)
                .kpi("overdue-bills", "Overdue bills", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + OVERDUE), BILLING_LINK)
                .kpi("accounts", "Residents with overdue bills", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(DISTINCT d.resident_id)" + OVERDUE), BILLING_LINK)
                .chart("age", "Owed by age", ChartType.BAR, Unit.CURRENCY, "Owed",
                        sql.points(query, "SELECT a.age, SUM(a.owed) FROM (SELECT d.owed, d.due_date, CASE" + DAYS_LATE_BANDS
                                + " ELSE 'Over 90 days late' END AS age" + OWED + ") a GROUP BY a.age ORDER BY MAX(a.due_date) DESC"))
                .table("blocks", "Owed by block",
                        List.of(Column.text("block", "Block"), new Column("bills", "Unpaid bills", Unit.COUNT),
                                new Column("owed", "Owed", Unit.CURRENCY), new Column("overdue", "Overdue", Unit.CURRENCY),
                                new Column("over90", "Over 90 days late", Unit.CURRENCY)),
                        sql.rows(query, "SELECT g.block_name AS block, COUNT(*) AS bills, SUM(g.owed) AS owed,"
                                + " SUM(CASE WHEN g.due_date < CURRENT_DATE THEN g.owed ELSE 0 END) AS overdue,"
                                + " SUM(CASE WHEN g.due_date < CURRENT_DATE - 90 THEN g.owed ELSE 0 END) AS over90"
                                + " FROM (SELECT " + BLOCK + " AS block_name, x.owed, x.due_date FROM (SELECT d.resident_id, d.due_date,"
                                + " d.owed" + OWED + ") x LEFT JOIN manacommunity.app_user u ON u.id = x.resident_id) g"
                                + " GROUP BY g.block_name ORDER BY SUM(g.owed) DESC LIMIT 100"))
                .note("These are the dues as they stand today, whatever period is chosen. The block is the one in the profile"
                        + " of the resident the bill is addressed to.");
    }

    private void expenses(AnalyticsQuery query, AnalyticsReport.Builder report) {
        List<Map<String, Object>> byCategory = new ArrayList<>();
        Map<ExpenseCategory, BigDecimal[]> totals = new EnumMap<>(ExpenseCategory.class);
        sql.rows(query, "SELECT e.category AS category, COUNT(*) AS items, SUM(e.amount) AS amount" + SPENT + "GROUP BY e.category")
                .forEach(row -> {
                    BigDecimal[] total = totals.computeIfAbsent(category(row), c -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
                    total[0] = total[0].add(amount(row, "items"));
                    total[1] = total[1].add(amount(row, "amount"));
                });
        totals.entrySet().stream()
                .sorted(Comparator.comparing((Map.Entry<ExpenseCategory, BigDecimal[]> e) -> e.getValue()[1]).reversed())
                .forEach(e -> byCategory.add(row("category", label(e.getKey()), "items", e.getValue()[0], "amount", e.getValue()[1])));
        report.kpi("spent", "Spent", Unit.CURRENCY, sql.change(query, "SELECT COALESCE(SUM(e.amount), 0)" + SPENT), Better.DOWN, BOOKS_LINK)
                .kpi("items", "Expenses", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + SPENT), Better.NEITHER, BOOKS_LINK)
                .kpi("to-pay", "Approved, not yet paid out", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(e.amount), 0)" + EXPENSES + "AND e.status = 'APPROVED'"), BOOKS_LINK)
                .kpi("to-approve", "Waiting for approval", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(e.amount), 0)" + TO_APPROVE), BOOKS_LINK)
                .attention("approvals", "Expenses waiting for approval", sql.number(query, "SELECT COUNT(*)" + TO_APPROVE),
                        Severity.WARNING, BOOKS_LINK)
                .chart("trend", "Spent", ChartType.LINE, Unit.CURRENCY, "Spent",
                        sql.trend(query, "SELECT " + SPENT_ON + ", SUM(e.amount)" + SPENT + "GROUP BY " + SPENT_ON))
                .chart("categories", "Spent by category", ChartType.BAR, Unit.CURRENCY, "Spent",
                        byCategory.stream().map(r -> new Point((String) r.get("category"), List.of((BigDecimal) r.get("amount")))).toList())
                .table("category-detail", "Spent by category",
                        List.of(Column.text("category", "Category"), new Column("items", "Expenses", Unit.COUNT),
                                new Column("amount", "Spent", Unit.CURRENCY)), byCategory)
                .note("Spent is the society's expenses that were approved or paid, by the date they were raised. Rejected ones and"
                        + " ones waiting for approval are left out. Vendor bills have their own page and are not added in."
                        + " Salaries paid through payroll go straight to the ledger and are not included.");
    }

    private void budget(AnalyticsQuery query, AnalyticsReport.Builder report) {
        LocalDate end = query.to();
        LocalDate start = LocalDate.of(end.getMonthValue() >= 4 ? end.getYear() : end.getYear() - 1, 4, 1);
        AnalyticsQuery year = new AnalyticsQuery(query.communityId(), query.userId(), start, start.plusYears(1).minusDays(1));
        Map<ExpenseCategory, BigDecimal> budgets = new EnumMap<>(ExpenseCategory.class);
        // A financial year is stored as 2026-27; :to is the first day of the next one.
        sql.rows(year, "SELECT a.category AS category, SUM(a.allocated_amount) AS amount FROM manacommunity.budget_allocations a"
                        + " WHERE a.community_id = :communityId AND a.financial_year = CONCAT(TO_CHAR(CAST(:from AS TIMESTAMP), 'YYYY'),"
                        + " '-', TO_CHAR(CAST(:to AS TIMESTAMP), 'YY')) GROUP BY a.category")
                .forEach(row -> budgets.merge(category(row), amount(row, "amount"), BigDecimal::add));
        Map<ExpenseCategory, BigDecimal> spent = new EnumMap<>(ExpenseCategory.class);
        sql.rows(year, "SELECT e.category AS category, SUM(e.amount) AS amount" + SPENT + "GROUP BY e.category")
                .forEach(row -> spent.merge(category(row), amount(row, "amount"), BigDecimal::add));

        List<Point> points = new ArrayList<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        long over = 0;
        for (ExpenseCategory category : ExpenseCategory.values()) {
            if (!budgets.containsKey(category) && !spent.containsKey(category)) {
                continue;
            }
            BigDecimal planned = budgets.getOrDefault(category, BigDecimal.ZERO);
            BigDecimal used = spent.getOrDefault(category, BigDecimal.ZERO);
            if (planned.signum() > 0 && used.compareTo(planned) > 0) {
                over++;
            }
            points.add(new Point(label(category), List.of(planned, used)));
            rows.add(row("category", label(category), "budget", planned, "spent", used, "remaining", planned.subtract(used),
                    "used", AnalyticsSql.percent(used, planned)));
        }
        BigDecimal planned = budgets.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal used = spent.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        report.kpi("budget", "Budget for the year", Unit.CURRENCY, planned, BUDGET_LINK)
                .kpi("spent", "Spent in the year", Unit.CURRENCY, used, BOOKS_LINK)
                .kpi("remaining", "Left to spend", Unit.CURRENCY, planned.subtract(used), BUDGET_LINK)
                .kpi("used", "Budget used", Unit.PERCENT, AnalyticsSql.percent(used, planned), BUDGET_LINK)
                .attention("over-budget", "Categories over budget", BigDecimal.valueOf(over), Severity.WARNING, BUDGET_LINK)
                .chart("categories", "Budget and spending", ChartType.BAR, Unit.CURRENCY, List.of("Budget", "Spent"), points)
                .table("category-detail", "Budget by category",
                        List.of(Column.text("category", "Category"), new Column("budget", "Budget", Unit.CURRENCY),
                                new Column("spent", "Spent", Unit.CURRENCY), new Column("remaining", "Left", Unit.CURRENCY),
                                new Column("used", "Used", Unit.PERCENT)), rows)
                .note("Covers the whole financial year from " + start + " to " + year.to() + ", the one the chosen period ends in."
                        + " Spending is approved and paid expenses, with or without a budget for them, but not payroll.");
    }

    private void vendors(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String received = VENDOR_BILLS + "AND b.status <> 'DRAFT' AND b.bill_date >= :from AND b.bill_date < :to ";
        report.kpi("due", "Owed to vendors now", Unit.CURRENCY, sql.number(query, "SELECT COALESCE(SUM(b.balance_due), 0)" + VENDOR_DUE), BOOKS_LINK)
                .kpi("overdue", "Past its due date", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(b.balance_due), 0)" + VENDOR_DUE + "AND b.due_date < CURRENT_DATE"), BOOKS_LINK)
                .kpi("bills", "Bills received", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + received), Better.NEITHER, BOOKS_LINK)
                .kpi("billed", "Value of bills received", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(b.net_payable), 0)" + received), Better.NEITHER, BOOKS_LINK)
                .attention("overdue-bills", "Vendor bills past their due date",
                        sql.number(query, "SELECT COUNT(*)" + VENDOR_DUE + "AND b.due_date < CURRENT_DATE"), Severity.CRITICAL, BOOKS_LINK)
                .attention("to-approve", "Vendor bills waiting for approval",
                        sql.number(query, "SELECT COUNT(*)" + VENDOR_DUE + "AND b.status = 'RECEIVED'"), Severity.WARNING, BOOKS_LINK)
                .chart("status", "Owed by stage", ChartType.DONUT, Unit.CURRENCY, "Owed",
                        sql.points(query, "SELECT b.status, SUM(b.balance_due)" + VENDOR_DUE + "GROUP BY b.status ORDER BY 2 DESC"))
                .chart("due-in", "When it is due", ChartType.BAR, Unit.CURRENCY, "Owed",
                        sql.points(query, "SELECT w.due_in, SUM(w.balance_due) FROM (SELECT b.balance_due, b.due_date, CASE"
                                + " WHEN b.due_date IS NULL THEN 'No due date'"
                                + " WHEN b.due_date < CURRENT_DATE - 30 THEN 'Over 30 days late'"
                                + " WHEN b.due_date < CURRENT_DATE THEN 'Up to 30 days late'"
                                + " WHEN b.due_date <= CURRENT_DATE + 7 THEN 'Next 7 days'"
                                + " WHEN b.due_date <= CURRENT_DATE + 30 THEN 'Next 8–30 days'"
                                + " ELSE 'Later' END AS due_in" + VENDOR_DUE + ") w GROUP BY w.due_in"
                                + " ORDER BY CASE WHEN MIN(w.due_date) IS NULL THEN 1 ELSE 0 END, MIN(w.due_date)"))
                .table("vendor-detail", "Owed by vendor",
                        List.of(Column.text("vendor", "Vendor"), new Column("bills", "Unpaid bills", Unit.COUNT),
                                new Column("due", "Owed", Unit.CURRENCY), new Column("overdue", "Past due", Unit.CURRENCY)),
                        sql.rows(query, "SELECT COALESCE(b.vendor_name, 'Not named') AS vendor, COUNT(*) AS bills,"
                                + " SUM(b.balance_due) AS due,"
                                + " SUM(CASE WHEN b.due_date < CURRENT_DATE THEN b.balance_due ELSE 0 END) AS overdue" + VENDOR_DUE
                                + "GROUP BY COALESCE(b.vendor_name, 'Not named') ORDER BY SUM(b.balance_due) DESC LIMIT 100"))
                .note("Amounts are what is payable to the vendor: GST added and tax deducted at source taken off. Drafts are left"
                        + " out. These are the society's own bills, not sales by vendors to residents.");
    }

    private void reconciliation(AnalyticsQuery query, AnalyticsReport.Builder report) {
        BigDecimal lines = sql.number(query, "SELECT COUNT(*)" + LINES_IN_PERIOD);
        BigDecimal matched = sql.number(query, "SELECT COUNT(*)" + LINES_IN_PERIOD
                + "AND l.match_status IN ('MATCHED_PAYMENT', 'MATCHED_INVOICE')");
        report.kpi("matched", "Bank lines matched in period", Unit.PERCENT, AnalyticsSql.percent(matched, lines), RECONCILIATION_LINK)
                .kpi("open", "Bank lines not matched", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + OPEN_LINES), RECONCILIATION_LINK)
                .kpi("money-in", "Money in, not matched", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(l.credit_amount), 0)" + OPEN_LINES), RECONCILIATION_LINK)
                .kpi("money-out", "Money out, not matched", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(l.debit_amount), 0)" + OPEN_LINES), RECONCILIATION_LINK)
                .attention("claims", "Offline payments waiting to be checked",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.offline_payment_claim o"
                                + " WHERE o.community_id = :communityId AND o.status = 'PENDING'"), Severity.WARNING, "/finance/office")
                .attention("cheques", "Cheques not yet cleared",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.cheque_payment_record q"
                                + " WHERE q.community_id = :communityId AND q.status IN ('IN_HAND', 'DEPOSITED')"),
                        Severity.INFO, RECONCILIATION_LINK)
                .attention("settlements", "Gateway settlements not reconciled",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.pg_settlement g"
                                + " WHERE g.community_id = :communityId AND g.status = 'PENDING'"), Severity.WARNING, RECONCILIATION_LINK)
                .chart("status", "Bank lines in period", ChartType.DONUT, Unit.COUNT, "Lines",
                        sql.points(query, "SELECT CASE l.match_status WHEN 'MATCHED_PAYMENT' THEN 'Matched to a payment'"
                                + " WHEN 'MATCHED_INVOICE' THEN 'Matched to a bill' WHEN 'SUSPENSE' THEN 'Set aside'"
                                + " ELSE 'Not matched' END, COUNT(*)" + LINES_IN_PERIOD + "GROUP BY l.match_status ORDER BY 2 DESC"))
                .chart("age", "Age of lines not matched", ChartType.BAR, Unit.COUNT, "Lines",
                        sql.points(query, "SELECT a.age, COUNT(*) FROM (SELECT l.value_date, CASE"
                                + " WHEN l.value_date >= CURRENT_DATE - 7 THEN 'Up to 7 days'"
                                + " WHEN l.value_date >= CURRENT_DATE - 30 THEN '8–30 days'"
                                + " WHEN l.value_date >= CURRENT_DATE - 90 THEN '31–90 days'"
                                + " ELSE 'Over 90 days' END AS age" + OPEN_LINES + ") a GROUP BY a.age ORDER BY MAX(a.value_date) DESC"))
                .table("statements", "Bank statements",
                        List.of(Column.text("period", "Statement"), Column.text("state", "State"),
                                new Column("entries", "Lines", Unit.COUNT), new Column("unmatched", "Not matched", Unit.COUNT)),
                        sql.rows(query, "SELECT s.statement_month AS period,"
                                + " CASE WHEN s.status = 'LOCKED' THEN 'Closed' ELSE 'Open' END AS state, COUNT(l.id) AS entries,"
                                + " SUM(CASE WHEN l.match_status IN ('UNMATCHED', 'SUSPENSE') THEN 1 ELSE 0 END) AS unmatched"
                                + " FROM manacommunity.brs_session s LEFT JOIN manacommunity.brs_line l ON l.session_id = s.id"
                                + " WHERE s.community_id = :communityId GROUP BY s.id, s.statement_month, s.status, s.created_at"
                                + " ORDER BY s.created_at DESC LIMIT 50"))
                .note("Only bank statements uploaded on the reconciliation screen are counted. Lines set aside count as not matched.");
    }

    /** Free-text expense categories fall under the same budget heads as in the budget report. */
    private static ExpenseCategory category(Map<String, Object> row) {
        return BudgetService.mapCategory((String) row.get("category"));
    }

    private static BigDecimal amount(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }

    private static String label(ExpenseCategory category) {
        String name = category.name().replace("OpEx_", "").replace("CapEx_", "New ").replace('_', ' ');
        return name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    /** A table row; unlike {@code Map.of} it may hold a null, such as a percentage of nothing. */
    private static Map<String, Object> row(Object... keysAndValues) {
        Map<String, Object> row = new HashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            row.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return row;
    }
}
