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
 * Community events: scheduled gatherings, registrations, check-ins, pooja seva bookings,
 * sponsorship fundraising, expenses and volunteers. Live columns used throughout:
 * {@code event_expense.expense_status}, {@code event_sponsor.sponsor_status}/{@code sponsor_tier},
 * and {@code event_volunteer.volunteer_status}; duplicate stale {@code status}/{@code tier} columns
 * and unpopulated meal/participant check-in flags are intentionally excluded.
 */
@Component
@RequiredArgsConstructor
public class EventsAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "events", "Events", "Community",
            "Gatherings, registrations, check-ins, pooja bookings, sponsors and expenses",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_EVENTS),
            List.of(
                    PermissionConstants.CREATE_EVENT,
                    PermissionConstants.VIEW_ADMIN_DASHBOARD,
                    PermissionConstants.MANAGE_EVENT_FORMS,
                    PermissionConstants.VIEW_ADMIN),
            List.of(
                    new Page("overview", "Overview", "Events scheduled, registrations made and fees collected"),
                    new Page("attendance", "Attendance", "Registrations, headcount, check-ins and cancellations"),
                    new Page("pooja", "Pooja and seva", "Pooja bookings, devotees and seva fees"),
                    new Page("fundraising", "Sponsors", "Sponsorship pledges, receipts and tiers"),
                    new Page("operations", "Expenses and volunteers", "Approved event spending and volunteer shifts")));

    private static final String EVENTS = " FROM manacommunity.event_community e WHERE e.community_id = :communityId ";
    private static final String EVENTS_PERIOD = EVENTS + "AND e.created_at >= :from AND e.created_at < :to ";
    private static final String REGS = " FROM manacommunity.event_booking_registrations r WHERE r.community_id = :communityId ";
    private static final String REGS_PERIOD = REGS + "AND r.created_at >= :from AND r.created_at < :to ";
    private static final String POOJA = " FROM manacommunity.event_pooja_user_registrations p WHERE p.community_id = :communityId ";
    private static final String POOJA_PERIOD = POOJA + "AND p.created_at >= :from AND p.created_at < :to ";
    private static final String SPONSORS = " FROM manacommunity.event_sponsor s WHERE s.community_id = :communityId ";
    private static final String SPONSORS_PERIOD = SPONSORS + "AND s.created_at >= :from AND s.created_at < :to ";
    private static final String EXPENSES = " FROM manacommunity.event_expense x WHERE x.community_id = :communityId ";
    private static final String EXPENSES_PERIOD = EXPENSES + "AND x.created_at >= :from AND x.created_at < :to ";
    private static final String VOLUNTEERS = " FROM manacommunity.event_volunteer v WHERE v.community_id = :communityId ";
    private static final String VOLUNTEERS_PERIOD = VOLUNTEERS + "AND v.created_at >= :from AND v.created_at < :to ";

    private static final String LINK = "/events";
    private static final String ADMIN_LINK = "/event-admin";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "attendance" -> attendance(query, report);
            case "pooja" -> pooja(query, report);
            case "fundraising" -> fundraising(query, report);
            case "operations" -> operations(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("created", "Events created", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + EVENTS_PERIOD), Better.UP, ADMIN_LINK)
                .kpi("upcoming", "Upcoming published events", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + EVENTS
                                + "AND e.status IN ('PUBLISHED', 'ACTIVE') AND e.start_date >= CURRENT_DATE"), LINK)
                .kpi("registrations", "Registrations", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REGS_PERIOD + "AND r.status <> 'CANCELLED'"), Better.UP, LINK)
                .kpi("fees", "Registration fees collected", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(r.booking_fee), 0)" + REGS_PERIOD
                                + "AND r.status <> 'CANCELLED' AND r.payment_status = 'PAID'"), Better.UP, ADMIN_LINK)
                .attention("pending-expenses", "Event expenses waiting for approval",
                        sql.number(query, "SELECT COUNT(*)" + EXPENSES + "AND x.expense_status = 'PENDING'"),
                        Severity.WARNING, ADMIN_LINK)
                .chart("trend", "Events and registrations", ChartType.LINE, Unit.COUNT,
                        List.of("Events", "Registrations"),
                        sql.trend(query,
                                "SELECT CAST(e.created_at AS DATE), COUNT(*)" + EVENTS_PERIOD
                                        + "GROUP BY CAST(e.created_at AS DATE)",
                                "SELECT CAST(r.created_at AS DATE), COUNT(*)" + REGS_PERIOD
                                        + "AND r.status <> 'CANCELLED' GROUP BY CAST(r.created_at AS DATE)"))
                .chart("type", "Events by type", ChartType.DONUT, Unit.COUNT, "Events",
                        sql.points(query, "SELECT e.type, COUNT(*)" + EVENTS_PERIOD + "GROUP BY e.type ORDER BY 2 DESC"))
                .chart("status", "Events by status", ChartType.BAR, Unit.COUNT, "Events",
                        sql.points(query, "SELECT e.status, COUNT(*)" + EVENTS_PERIOD + "GROUP BY e.status ORDER BY 2 DESC"))
                .note("Configured event capacity uses max_attendees because remaining spots are decremented in capacity.");
    }

    private void attendance(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change registered = sql.change(query,
                "SELECT COUNT(*)" + REGS_PERIOD + "AND r.status <> 'CANCELLED'");
        AnalyticsSql.Change checkedIn = sql.change(query,
                "SELECT COUNT(*)" + REGS_PERIOD + "AND r.status <> 'CANCELLED' AND r.checked_in = TRUE");
        report.kpi("registrations", "Active registrations", Unit.COUNT, registered, Better.UP, ADMIN_LINK)
                .kpi("headcount", "Attendees registered", Unit.COUNT,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(r.devotee_count, 1)), 0)" + REGS_PERIOD
                                + "AND r.status <> 'CANCELLED'"), Better.UP, ADMIN_LINK)
                .kpi("checked-in", "Checked in", Unit.COUNT, checkedIn, Better.UP, ADMIN_LINK)
                .kpi("turnout", "Check-in rate", Unit.PERCENT, AnalyticsSql.percent(checkedIn, registered), Better.UP, ADMIN_LINK)
                .kpi("cancelled", "Cancelled registrations", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REGS_PERIOD + "AND r.status = 'CANCELLED'"), Better.DOWN, ADMIN_LINK)
                .chart("source", "Registration source", ChartType.DONUT, Unit.COUNT, "Registrations",
                        sql.points(query, "SELECT r.registration_source, COUNT(*)" + REGS_PERIOD
                                + "GROUP BY r.registration_source ORDER BY 2 DESC"))
                .chart("checkin-trend", "Registrations and check-ins", ChartType.LINE, Unit.COUNT,
                        List.of("Registrations", "Checked in"),
                        sql.trend(query,
                                "SELECT CAST(r.created_at AS DATE), COUNT(*)" + REGS_PERIOD
                                        + "AND r.status <> 'CANCELLED' GROUP BY CAST(r.created_at AS DATE)",
                                "SELECT CAST(r.checked_in_at AS DATE), COUNT(*)" + REGS
                                        + "AND r.checked_in_at >= :from AND r.checked_in_at < :to GROUP BY CAST(r.checked_in_at AS DATE)"))
                .table("by-activity", "Registrations by activity",
                        List.of(Column.text("activity", "Activity"),
                                new Column("registrations", "Registrations", Unit.COUNT),
                                new Column("checked_in", "Checked in", Unit.COUNT),
                                new Column("cancelled", "Cancelled", Unit.COUNT)),
                        sql.rows(query, "SELECT r.activity_title AS activity,"
                                + " SUM(CASE WHEN r.status <> 'CANCELLED' THEN 1 ELSE 0 END) AS registrations,"
                                + " SUM(CASE WHEN r.checked_in = TRUE THEN 1 ELSE 0 END) AS checked_in,"
                                + " SUM(CASE WHEN r.status = 'CANCELLED' THEN 1 ELSE 0 END) AS cancelled"
                                + REGS_PERIOD + "GROUP BY r.activity_title ORDER BY registrations DESC LIMIT 100"));
    }

    private void pooja(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("bookings", "Pooja bookings", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + POOJA_PERIOD + "AND p.status <> 'CANCELLED'"), Better.UP, LINK)
                .kpi("devotees", "Devotees covered", Unit.COUNT,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(p.devotee_count, 1)), 0)" + POOJA_PERIOD
                                + "AND p.status <> 'CANCELLED'"), Better.UP, LINK)
                .kpi("fees", "Seva fees paid", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(p.booking_fee), 0)" + POOJA_PERIOD
                                + "AND p.status <> 'CANCELLED' AND p.payment_status = 'PAID'"), Better.UP, ADMIN_LINK)
                .kpi("cancelled", "Cancelled", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + POOJA_PERIOD + "AND p.status = 'CANCELLED'"), Better.DOWN, LINK)
                .chart("category", "Bookings by category", ChartType.BAR, Unit.COUNT, "Bookings",
                        sql.points(query, "SELECT COALESCE(p.category, 'Pooja'), COUNT(*)" + POOJA_PERIOD
                                + "AND p.status <> 'CANCELLED' GROUP BY COALESCE(p.category, 'Pooja') ORDER BY 2 DESC"))
                .chart("trend", "Pooja bookings over time", ChartType.LINE, Unit.COUNT, "Bookings",
                        sql.trend(query, "SELECT CAST(p.created_at AS DATE), COUNT(*)" + POOJA_PERIOD
                                + "GROUP BY CAST(p.created_at AS DATE)"))
                .table("slots", "Popular seva slots",
                        List.of(Column.text("slot", "Slot"),
                                new Column("bookings", "Bookings", Unit.COUNT),
                                new Column("devotees", "Devotees", Unit.COUNT),
                                new Column("fees", "Fees paid", Unit.CURRENCY)),
                        sql.rows(query, "SELECT COALESCE(p.pooja_slot_name, 'General seva') AS slot,"
                                + " COUNT(*) AS bookings,"
                                + " COALESCE(SUM(COALESCE(p.devotee_count, 1)), 0) AS devotees,"
                                + " COALESCE(SUM(CASE WHEN p.payment_status = 'PAID' THEN p.booking_fee ELSE 0 END), 0) AS fees"
                                + POOJA_PERIOD + "AND p.status <> 'CANCELLED'"
                                + " GROUP BY COALESCE(p.pooja_slot_name, 'General seva') ORDER BY bookings DESC LIMIT 100"))
                .note("Individual participant check-in flags are not populated by the current pooja workflow and are omitted.");
    }

    private void fundraising(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("sponsors", "Confirmed sponsors", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + SPONSORS_PERIOD + "AND s.sponsor_status = 'CONFIRMED'"), Better.UP, ADMIN_LINK)
                .kpi("pledged", "Amount pledged", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(s.amount_pledged, 0)), 0)" + SPONSORS_PERIOD
                                + "AND s.sponsor_status <> 'DECLINED'"), Better.UP, ADMIN_LINK)
                .kpi("received", "Amount received", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(s.amount_received, 0)), 0)" + SPONSORS_PERIOD
                                + "AND s.sponsor_status <> 'DECLINED'"), Better.UP, ADMIN_LINK)
                .kpi("pending", "Pending sponsor confirmations", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + SPONSORS + "AND s.sponsor_status = 'PENDING'"), ADMIN_LINK)
                .attention("pending-sponsors", "Sponsorship commitments awaiting confirmation",
                        sql.number(query, "SELECT COUNT(*)" + SPONSORS + "AND s.sponsor_status = 'PENDING'"),
                        Severity.INFO, ADMIN_LINK)
                .chart("tier", "Confirmed pledges by tier", ChartType.BAR, Unit.CURRENCY, "Pledged",
                        sql.points(query, "SELECT s.sponsor_tier, COALESCE(SUM(COALESCE(s.amount_pledged, 0)), 0)"
                                + SPONSORS_PERIOD + "AND s.sponsor_status <> 'DECLINED' GROUP BY s.sponsor_tier ORDER BY 2 DESC"))
                .chart("status", "Sponsor status", ChartType.DONUT, Unit.COUNT, "Sponsors",
                        sql.points(query, "SELECT s.sponsor_status, COUNT(*)" + SPONSORS_PERIOD + "GROUP BY s.sponsor_status ORDER BY 2 DESC"))
                .table("sponsor-list", "Sponsorships in this period",
                        List.of(Column.text("name", "Sponsor"), Column.text("tier", "Tier"),
                                Column.text("status", "Status"),
                                new Column("pledged", "Pledged", Unit.CURRENCY),
                                new Column("received", "Received", Unit.CURRENCY)),
                        sql.rows(query, "SELECT s.name AS name, s.sponsor_tier AS tier, s.sponsor_status AS status,"
                                + " COALESCE(s.amount_pledged, 0) AS pledged,"
                                + " COALESCE(s.amount_received, 0) AS received"
                                + SPONSORS_PERIOD + "ORDER BY COALESCE(s.amount_pledged, 0) DESC LIMIT 100"));
    }

    private void operations(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("approved-spend", "Approved or paid expenses", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(x.amount), 0)" + EXPENSES_PERIOD
                                + "AND x.expense_status IN ('APPROVED', 'PAID')"), Better.DOWN, ADMIN_LINK)
                .kpi("pending-spend", "Pending expenses", Unit.CURRENCY,
                        sql.number(query, "SELECT COALESCE(SUM(x.amount), 0)" + EXPENSES
                                + "AND x.expense_status = 'PENDING'"), ADMIN_LINK)
                .kpi("volunteers", "Volunteers assigned", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + VOLUNTEERS_PERIOD), Better.UP, ADMIN_LINK)
                .kpi("volunteers-checked", "Volunteers checked in", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + VOLUNTEERS_PERIOD
                                + "AND v.volunteer_status IN ('CHECKED_IN', 'CHECKED_OUT')"), Better.UP, ADMIN_LINK)
                .chart("expense-category", "Approved spend by category", ChartType.BAR, Unit.CURRENCY, "Amount",
                        sql.points(query, "SELECT COALESCE(x.category, 'General'), COALESCE(SUM(x.amount), 0)"
                                + EXPENSES_PERIOD + "AND x.expense_status IN ('APPROVED', 'PAID')"
                                + " GROUP BY COALESCE(x.category, 'General') ORDER BY 2 DESC"))
                .chart("funding-source", "Spend by funding source", ChartType.DONUT, Unit.CURRENCY, "Amount",
                        sql.points(query, "SELECT x.funding_source, COALESCE(SUM(x.amount), 0)" + EXPENSES_PERIOD
                                + "AND x.expense_status <> 'REJECTED' GROUP BY x.funding_source ORDER BY 2 DESC"))
                .chart("volunteer-status", "Volunteer check-in status", ChartType.BAR, Unit.COUNT, "Volunteers",
                        sql.points(query, "SELECT v.volunteer_status, COUNT(*)" + VOLUNTEERS_PERIOD
                                + "GROUP BY v.volunteer_status ORDER BY 2 DESC"))
                .table("expense-items", "Recent event expenses",
                        List.of(Column.text("description", "Description"), Column.text("category", "Category"),
                                Column.text("status", "Status"), new Column("amount", "Amount", Unit.CURRENCY)),
                        sql.rows(query, "SELECT x.description AS description, COALESCE(x.category, 'General') AS category,"
                                + " x.expense_status AS status, x.amount AS amount"
                                + EXPENSES_PERIOD + "ORDER BY x.amount DESC LIMIT 100"));
    }
}
