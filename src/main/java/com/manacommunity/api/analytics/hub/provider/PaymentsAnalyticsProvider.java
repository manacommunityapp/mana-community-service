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
import com.manacommunity.api.constants.PermissionConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Payments residents make through the app, whoever the money is for. {@code payment_order} holds every one of them,
 * in rupees; module tables such as food or shop payments repeat the same money and are not read. Wallet top-ups are
 * not payment orders and appear only on the wallet page.
 */
@Component
@RequiredArgsConstructor
public class PaymentsAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "payments", "Payments", "Finance", "Payments, failures, refunds, settlements and resident wallets",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_PAYMENTS, ModuleConstants.MODULE_FINANCE_MGMT),
            List.of(PermissionConstants.MANAGE_VENDOR_PAYMENTS),
            List.of(
                    new Page("overview", "Overview", "Payments started, completed and refunded"),
                    new Page("failures", "Failures", "Payments that failed, expired or were never finished"),
                    new Page("refunds", "Refunds", "Money returned and refunds still waiting"),
                    new Page("sources", "Methods and modules", "How people pay and what they pay for"),
                    new Page("settlements", "Settlements", "Gateway settlements and charges the office recorded"),
                    new Page("wallet", "Community wallet", "Advances residents hold with the society and how they use them")));

    private static final String STARTED = " FROM manacommunity.payment_order p WHERE p.community_id = :communityId"
            + " AND p.created_at >= :from AND p.created_at < :to ";
    /** A payment that was refunded later did succeed, so it stays in and the refund is shown beside it. */
    private static final String SUCCEEDED = "p.status IN ('SUCCESS', 'PARTIALLY_REFUNDED', 'REFUNDED', 'REFUND_PENDING')";
    private static final String TAKEN = STARTED + "AND " + SUCCEEDED + " ";
    private static final String FAILED = STARTED + "AND p.status = 'FAILED' ";
    private static final String WAITING_REFUNDS = " FROM manacommunity.payment_order p WHERE p.community_id = :communityId"
            + " AND p.status = 'REFUND_PENDING' ";
    private static final String BY_DAY = "GROUP BY CAST(p.created_at AS DATE)";

    private static final String SETTLEMENTS = " FROM manacommunity.pg_settlement s WHERE s.community_id = :communityId ";
    private static final String SETTLED = SETTLEMENTS + "AND s.settlement_date >= :from AND s.settlement_date < :to ";
    private static final String CHARGES = "COALESCE(s.mdr_amount, 0) + COALESCE(s.gst_on_mdr, 0)";

    private static final String WALLETS = " FROM manacommunity.community_resident_wallets w WHERE w.community_id = :communityId ";
    private static final String MOVED_AT = "COALESCE(t.completed_at, t.initiated_at)";
    private static final String MOVES = " FROM manacommunity.community_wallet_transactions t WHERE t.community_id = :communityId"
            + " AND t.status = 'COMPLETED' AND " + MOVED_AT + " >= :from AND " + MOVED_AT + " < :to ";
    private static final String TOP_UPS = MOVES + "AND t.txn_type = 'TOPUP' ";
    /** A refunded debit is marked REVERSED, so it is not in here and its refund must not be taken off again. */
    private static final String USED = MOVES + "AND t.direction = 'DEBIT' ";

    private static final String LINK = "/payments-ops";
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
            case "failures" -> failures(query, report);
            case "refunds" -> refunds(query, report);
            case "sources" -> sources(query, report);
            case "settlements" -> settlements(query, report);
            case "wallet" -> wallet(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change started = sql.change(query, "SELECT COUNT(*)" + STARTED);
        AnalyticsSql.Change taken = sql.change(query, "SELECT COUNT(*)" + TAKEN);
        report.kpi("started", "Payments started", Unit.COUNT, started, Better.NEITHER, LINK)
                .kpi("successful", "Successful", Unit.COUNT, taken, Better.UP, LINK)
                .kpi("success-rate", "Success rate", Unit.PERCENT, AnalyticsSql.percent(taken, started), Better.UP, null)
                .kpi("paid", "Paid", Unit.CURRENCY, sql.change(query, "SELECT COALESCE(SUM(p.amount), 0)" + TAKEN), Better.UP, LINK)
                .kpi("refunded", "Refunded", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.refunded_amount), 0)" + TAKEN), Better.DOWN, LINK)
                .kpi("net", "Paid less refunds", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.amount - p.refunded_amount), 0)" + TAKEN), Better.UP, null)
                .attention("refunds", "Refunds not yet completed", sql.number(query, "SELECT COUNT(*)" + WAITING_REFUNDS),
                        Severity.WARNING, LINK)
                .attention("disputes", "Open payment disputes",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.payment_dispute d"
                                + " WHERE d.community_id = :communityId AND d.status = 'OPEN'"), Severity.WARNING, LINK)
                .chart("amounts", "Paid and refunded", ChartType.LINE, Unit.CURRENCY, List.of("Paid", "Refunded"),
                        sql.trend(query, "SELECT CAST(p.created_at AS DATE), SUM(p.amount)" + TAKEN + BY_DAY,
                                "SELECT CAST(p.created_at AS DATE), SUM(p.refunded_amount)" + TAKEN + BY_DAY))
                .chart("status", "Payments by status", ChartType.DONUT, Unit.COUNT, "Payments",
                        sql.points(query, "SELECT p.status, COUNT(*)" + STARTED + "GROUP BY p.status ORDER BY 2 DESC"))
                .note("Covers all payments made in the app, including money for shops, service providers and other residents."
                        + " It is not the society's income.")
                .note("A refund is counted on the day the payment was made. Convenience fees and wallet top-ups are not included.");
    }

    private void failures(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change started = sql.change(query, "SELECT COUNT(*)" + STARTED);
        AnalyticsSql.Change failed = sql.change(query, "SELECT COUNT(*)" + FAILED);
        String unfinished = "p.status IN ('INITIATED', 'PENDING')";
        report.kpi("failed", "Failed", Unit.COUNT, failed, Better.DOWN, LINK)
                .kpi("failure-rate", "Failure rate", Unit.PERCENT, AnalyticsSql.percent(failed, started), Better.DOWN, null)
                .kpi("failed-amount", "Value of failed payments", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.amount), 0)" + FAILED), Better.DOWN, LINK)
                .kpi("expired", "Expired", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + STARTED + "AND p.status = 'EXPIRED'"), Better.DOWN, LINK)
                .kpi("unfinished", "Still unfinished", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + STARTED + "AND " + unfinished), LINK)
                .attention("to-confirm", "Payments a resident reported that are not confirmed",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.payment_order p WHERE p.community_id = :communityId"
                                + " AND " + unfinished + " AND p.gateway_payment_id IS NOT NULL"), Severity.WARNING, LINK)
                .chart("trend", "Successful and failed", ChartType.LINE, Unit.COUNT, List.of("Successful", "Failed"),
                        sql.trend(query, "SELECT CAST(p.created_at AS DATE), COUNT(*)" + TAKEN + BY_DAY,
                                "SELECT CAST(p.created_at AS DATE), COUNT(*)" + FAILED + BY_DAY))
                .table("methods", "By payment method", outcomeColumns("Method"), sql.rows(query, outcomes("p.gateway")))
                .table("modules", "By what was paid for", outcomeColumns("Paid for"), sql.rows(query, outcomes("p.reference_type")))
                .note("Someone who tries again after a failure starts a new payment, so one purchase can be counted more than once.");
    }

    private void refunds(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String refunded = TAKEN + "AND p.refunded_amount > 0 ";
        AnalyticsSql.Change amount = sql.change(query, "SELECT COALESCE(SUM(p.refunded_amount), 0)" + refunded);
        report.kpi("refunded", "Refunded", Unit.CURRENCY, amount, Better.DOWN, LINK)
                .kpi("payments", "Payments refunded", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + refunded), Better.DOWN, LINK)
                .kpi("share", "Share of money paid", Unit.PERCENT,
                        AnalyticsSql.percent(amount, sql.change(query, "SELECT COALESCE(SUM(p.amount), 0)" + TAKEN)), Better.DOWN, null)
                .kpi("waiting", "Waiting to be returned", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(COALESCE(p.pending_refund_amount, p.amount - p.refunded_amount)), 0)"
                                + WAITING_REFUNDS), LINK)
                .attention("errors", "Refunds the payment provider did not accept",
                        sql.number(query, "SELECT COUNT(*)" + WAITING_REFUNDS + "AND p.refund_error IS NOT NULL"), Severity.CRITICAL, LINK)
                .attention("waiting", "Refunds not yet completed", sql.number(query, "SELECT COUNT(*)" + WAITING_REFUNDS),
                        Severity.WARNING, LINK)
                .chart("trend", "Refunded", ChartType.LINE, Unit.CURRENCY, "Refunded",
                        sql.trend(query, "SELECT CAST(p.created_at AS DATE), SUM(p.refunded_amount)" + refunded + BY_DAY))
                .chart("modules", "Refunded by what was paid for", ChartType.BAR, Unit.CURRENCY, "Refunded",
                        sql.points(query, "SELECT p.reference_type, SUM(p.refunded_amount)" + refunded
                                + "GROUP BY p.reference_type ORDER BY 2 DESC"))
                .note("The date of a refund is not recorded, so refunds are counted on the day the payment was made. Refunds given"
                        + " outside the app are not known here.");
    }

    private void sources(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String net = "SELECT COALESCE(SUM(p.amount - p.refunded_amount), 0)" + TAKEN;
        report.kpi("society-bills", "Society bills", Unit.CURRENCY,
                        sql.change(query, net + "AND p.reference_type = 'MAINTENANCE_BILL'"), Better.UP, "/finance/billing")
                .kpi("other", "Everything else", Unit.CURRENCY,
                        sql.change(query, net + "AND p.reference_type <> 'MAINTENANCE_BILL'"), Better.NEITHER, LINK)
                .kpi("office", "Taken at the office", Unit.CURRENCY,
                        sql.change(query, net + "AND p.gateway = 'MANUAL'"), Better.NEITHER, LINK)
                .chart("methods", "Paid by method", ChartType.DONUT, Unit.CURRENCY, "Paid less refunds",
                        sql.points(query, "SELECT p.gateway, SUM(p.amount - p.refunded_amount)" + TAKEN
                                + "GROUP BY p.gateway ORDER BY 2 DESC"))
                .chart("modules", "What was paid for", ChartType.BAR, Unit.CURRENCY, "Paid less refunds",
                        sql.points(query, "SELECT p.reference_type, SUM(p.amount - p.refunded_amount)" + TAKEN
                                + "GROUP BY p.reference_type ORDER BY 2 DESC"))
                .table("method-detail", "Methods", moneyColumns("Method"), sql.rows(query, money("p.gateway")))
                .table("module-detail", "Paid for", moneyColumns("Paid for"), sql.rows(query, money("p.reference_type")))
                .note("Everything else is money for bookings, events, shops, service providers and other residents. Much of it is"
                        + " passed on to them, so it must not be read as society income.")
                .note("Wallet payments use money residents paid in earlier.");
    }

    private void settlements(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change gross = sql.change(query, "SELECT COALESCE(SUM(s.gross_amount), 0)" + SETTLED);
        AnalyticsSql.Change charges = sql.change(query, "SELECT COALESCE(SUM(" + CHARGES + "), 0)" + SETTLED);
        report.kpi("gross", "Settled before charges", Unit.CURRENCY, gross, Better.NEITHER, RECONCILIATION_LINK)
                .kpi("charges", "Gateway charges", Unit.CURRENCY, charges, Better.DOWN, RECONCILIATION_LINK)
                .kpi("net", "Received in the bank", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(s.net_amount), 0)" + SETTLED), Better.UP, RECONCILIATION_LINK)
                .kpi("charge-rate", "Charges as a share", Unit.PERCENT, AnalyticsSql.percent(charges, gross), Better.DOWN, null)
                .kpi("waiting", "Not reconciled now", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(s.net_amount), 0)" + SETTLEMENTS + "AND s.status = 'PENDING'"),
                        RECONCILIATION_LINK)
                .attention("waiting", "Settlements not reconciled",
                        sql.number(query, "SELECT COUNT(*)" + SETTLEMENTS + "AND s.status = 'PENDING'"), Severity.WARNING, RECONCILIATION_LINK)
                .chart("trend", "Received and charged", ChartType.LINE, Unit.CURRENCY, List.of("Received", "Charges"),
                        sql.trend(query, "SELECT s.settlement_date, SUM(s.net_amount)" + SETTLED + "GROUP BY s.settlement_date",
                                "SELECT s.settlement_date, SUM(" + CHARGES + ")" + SETTLED + "GROUP BY s.settlement_date"))
                .note("Settlements are typed in by the office from the gateway's statements. They are the same money as the payments"
                        + " on the other pages, not extra money.");
    }

    private void wallet(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("held", "Advances held now", Unit.CURRENCY, sql.number(query, "SELECT COALESCE(SUM(w.balance), 0)" + WALLETS), null)
                .kpi("maintenance", "Kept for maintenance", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(LEAST(w.maintenance_balance, w.balance)), 0)" + WALLETS), null)
                .kpi("residents", "Residents with a balance", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + WALLETS + "AND w.balance > 0"), null)
                .kpi("credit", "Credit in use", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(c.drawn_amount), 0) FROM manacommunity.community_wallet_credit_lines c"
                                + " JOIN manacommunity.community_resident_wallets w ON w.id = c.wallet_id"
                                + " WHERE w.community_id = :communityId AND c.status = 'ACTIVE'"), null)
                .kpi("top-ups", "Topped up", Unit.CURRENCY, sql.change(query, "SELECT COALESCE(SUM(t.amount), 0)" + TOP_UPS), Better.UP, null)
                .kpi("used", "Used", Unit.CURRENCY, sql.change(query, "SELECT COALESCE(SUM(t.amount), 0)" + USED), Better.NEITHER, null)
                .chart("trend", "Topped up and used", ChartType.LINE, Unit.CURRENCY, List.of("Topped up", "Used"),
                        sql.trend(query, "SELECT CAST(" + MOVED_AT + " AS DATE), SUM(t.amount)" + TOP_UPS + "GROUP BY CAST(" + MOVED_AT + " AS DATE)",
                                "SELECT CAST(" + MOVED_AT + " AS DATE), SUM(t.amount)" + USED + "GROUP BY CAST(" + MOVED_AT + " AS DATE)"))
                .chart("uses", "What wallets were used for", ChartType.BAR, Unit.CURRENCY, "Used",
                        sql.points(query, "SELECT t.txn_type, SUM(t.amount)" + USED + "GROUP BY t.txn_type ORDER BY 2 DESC"))
                .note("Advances belong to the residents until they are used. A top-up is not income: it becomes a payment only when it"
                        + " is used. Top-ups that were not completed and payments that were refunded to the wallet are left out.");
    }

    private static String outcomes(String group) {
        return "SELECT " + readable(group) + " AS name, COUNT(*) AS started,"
                + " SUM(CASE WHEN " + SUCCEEDED + " THEN 1 ELSE 0 END) AS successful,"
                + " SUM(CASE WHEN p.status = 'FAILED' THEN 1 ELSE 0 END) AS failed,"
                + " SUM(CASE WHEN p.status = 'EXPIRED' THEN 1 ELSE 0 END) AS expired,"
                + " ROUND(100.0 * SUM(CASE WHEN " + SUCCEEDED + " THEN 1 ELSE 0 END) / COUNT(*), 1) AS rate"
                + STARTED + "GROUP BY " + group + " ORDER BY started DESC LIMIT 50";
    }

    private static List<Column> outcomeColumns(String name) {
        return List.of(Column.text("name", name), new Column("started", "Started", Unit.COUNT),
                new Column("successful", "Successful", Unit.COUNT), new Column("failed", "Failed", Unit.COUNT),
                new Column("expired", "Expired", Unit.COUNT), new Column("rate", "Success rate", Unit.PERCENT));
    }

    private static String money(String group) {
        return "SELECT " + readable(group) + " AS name, COUNT(*) AS payments, SUM(p.amount) AS paid,"
                + " SUM(p.refunded_amount) AS refunded, SUM(p.amount - p.refunded_amount) AS net"
                + TAKEN + "GROUP BY " + group + " ORDER BY net DESC LIMIT 50";
    }

    private static List<Column> moneyColumns(String name) {
        return List.of(Column.text("name", name), new Column("payments", "Payments", Unit.COUNT),
                new Column("paid", "Paid", Unit.CURRENCY), new Column("refunded", "Refunded", Unit.CURRENCY),
                new Column("net", "Paid less refunds", Unit.CURRENCY));
    }

    /** Table cells are shown as stored, so HOME_SERVICE is written as "Home service" here. */
    private static String readable(String column) {
        String text = "REPLACE(CAST(" + column + " AS VARCHAR), '_', ' ')";
        return "CONCAT(SUBSTRING(" + text + ", 1, 1), LOWER(SUBSTRING(" + text + ", 2)))";
    }
}
