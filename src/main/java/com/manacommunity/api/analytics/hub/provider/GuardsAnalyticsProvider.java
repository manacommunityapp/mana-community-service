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

/** Guards: whether shifts are covered, patrol rounds, handovers between shifts, and incidents. */
@Component
@RequiredArgsConstructor
public class GuardsAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "guards", "Guards", "Security", "Shift cover, patrols, handovers and incidents",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_GUARDS),
            List.of(PermissionConstants.MANAGE_GUARDS),
            List.of(
                    new Page("cover", "Shift cover", "Planned shifts, attendance and lateness"),
                    new Page("patrols", "Patrols", "Rounds made and checkpoints skipped"),
                    new Page("handovers", "Handovers", "Notes passed from one shift to the next"),
                    new Page("incidents", "Incidents", "What was reported and how quickly it was closed")));

    private static final int LATE_AFTER_MINUTES = 15;
    private static final String SHIFTS = " FROM manacommunity.guard_shift s WHERE s.community_id = :communityId"
            + " AND s.status <> 'CANCELLED' ";
    private static final String STARTS = "CAST(CONCAT(s.shift_date, ' ', s.start_time) AS TIMESTAMP)";
    /** A shift that ends at or before the hour it starts ends the next day. */
    private static final String ENDS = "CASE WHEN s.end_time <= s.start_time"
            + " THEN CAST(CONCAT(s.shift_date, ' ', s.end_time) AS TIMESTAMP) + INTERVAL '1' DAY"
            + " ELSE CAST(CONCAT(s.shift_date, ' ', s.end_time) AS TIMESTAMP) END";
    private static final String DUE = SHIFTS + "AND s.shift_date >= :from AND s.shift_date < :to AND " + STARTS + " <= LOCALTIMESTAMP ";
    private static final String ATTENDED = "s.check_in_time IS NOT NULL";
    private static final String MISSED = "s.check_in_time IS NULL AND (s.status = 'MISSED' OR " + ENDS + " < LOCALTIMESTAMP)";
    private static final String LATE = "s.check_in_time > " + STARTS + " + INTERVAL '" + LATE_AFTER_MINUTES + "' MINUTE";
    private static final String HOURS_WORKED = "EXTRACT(EPOCH FROM (s.check_out_time - s.check_in_time)) / 3600.0";
    private static final String ALL_ROUNDS = " FROM manacommunity.patrol_round r WHERE r.community_id = :communityId ";
    private static final String ROUNDS = ALL_ROUNDS + "AND r.start_time >= :from AND r.start_time < :to ";
    private static final String STOPS = " FROM manacommunity.patrol_round_stop t JOIN manacommunity.patrol_round r ON r.id = t.round_id"
            + " WHERE r.community_id = :communityId AND t.logged_at >= :from AND t.logged_at < :to ";
    private static final String HANDOVERS = " FROM manacommunity.guard_shift_handover h WHERE h.community_id = :communityId"
            + " AND h.shift_date >= :from AND h.shift_date < :to ";
    private static final String ITEMS = " FROM manacommunity.guard_handover_item i"
            + " JOIN manacommunity.guard_shift_handover h ON h.id = i.handover_id WHERE h.community_id = :communityId"
            + " AND h.shift_date >= :from AND h.shift_date < :to ";
    private static final String DIARY = " FROM manacommunity.guard_daily_log d WHERE d.community_id = :communityId"
            + " AND d.log_date >= :from AND d.log_date < :to ";
    private static final String INCIDENTS = " FROM manacommunity.security_incident i WHERE i.community_id = :communityId ";
    private static final String REPORTED = INCIDENTS + "AND i.created_at >= :from AND i.created_at < :to ";
    private static final String CLOSED = INCIDENTS + "AND i.resolved_at >= :from AND i.resolved_at < :to ";
    private static final String STILL_OPEN = "i.status NOT IN ('RESOLVED', 'CLOSED')";
    private static final String HOURS_TO_CLOSE = "EXTRACT(EPOCH FROM (i.resolved_at - i.created_at)) / 3600.0";
    private static final String LINK = "/guards";
    private static final String HANDOVER_LINK = "/guard/handover";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "cover" -> cover(query, report);
            case "patrols" -> patrols(query, report);
            case "handovers" -> handovers(query, report);
            case "incidents" -> incidents(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void cover(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change due = sql.change(query, "SELECT COUNT(*)" + DUE);
        AnalyticsSql.Change attended = sql.change(query, "SELECT COUNT(*)" + DUE + "AND " + ATTENDED);
        report.kpi("cover", "Shifts covered", Unit.PERCENT, AnalyticsSql.percent(attended, due), Better.UP, LINK)
                .kpi("planned", "Shifts planned", Unit.COUNT, due, Better.NEITHER, LINK)
                .kpi("missed", "Shifts missed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + DUE + "AND " + MISSED), Better.DOWN, LINK)
                .kpi("late", "Late arrivals", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + DUE + "AND " + LATE), Better.DOWN, LINK)
                .kpi("guards", "Active guards", Unit.COUNT, sql.number(query, "SELECT COUNT(*) FROM manacommunity.guard_profile g"
                        + " WHERE g.community_id = :communityId AND g.status = 'ACTIVE'"), LINK)
                .kpi("on-duty", "On duty now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + SHIFTS
                        + "AND s.status = 'IN_PROGRESS' AND s.shift_date >= CURRENT_DATE - INTERVAL '1' DAY"), LINK)
                .attention("uncovered", "Shifts running now with nobody checked in",
                        sql.number(query, "SELECT COUNT(*)" + SHIFTS + "AND s.status = 'SCHEDULED' AND s.check_in_time IS NULL"
                                + " AND s.shift_date >= CURRENT_DATE - INTERVAL '1' DAY AND " + STARTS + " <= LOCALTIMESTAMP"
                                + " AND " + ENDS + " > LOCALTIMESTAMP"), Severity.CRITICAL, LINK)
                .chart("trend", "Shifts planned and covered", ChartType.LINE, Unit.COUNT, List.of("Planned", "Covered"),
                        sql.trend(query,
                                "SELECT s.shift_date, COUNT(*)" + DUE + "GROUP BY s.shift_date",
                                "SELECT s.shift_date, COUNT(*)" + DUE + "AND " + ATTENDED + " GROUP BY s.shift_date"))
                .chart("gates", "Missed shifts by gate", ChartType.BAR, Unit.COUNT, "Shifts",
                        sql.points(query, "SELECT s.gate, COUNT(*)" + DUE + "AND " + MISSED + " GROUP BY s.gate ORDER BY 2 DESC LIMIT 10"))
                .table("by-guard", "Shifts by guard",
                        List.of(Column.text("guard", "Guard"), new Column("planned", "Planned", Unit.COUNT),
                                new Column("covered", "Covered", Unit.COUNT), new Column("missed", "Missed", Unit.COUNT),
                                new Column("late", "Late", Unit.COUNT), new Column("hours", "Average shift", Unit.HOURS)),
                        sql.rows(query, "SELECT (SELECT g.full_name FROM manacommunity.guard_profile g WHERE g.id = s.guard_id) AS guard,"
                                + " COUNT(*) AS planned,"
                                + " SUM(CASE WHEN " + ATTENDED + " THEN 1 ELSE 0 END) AS covered,"
                                + " SUM(CASE WHEN " + MISSED + " THEN 1 ELSE 0 END) AS missed,"
                                + " SUM(CASE WHEN " + LATE + " THEN 1 ELSE 0 END) AS late,"
                                + " ROUND(AVG(" + HOURS_WORKED + "), 1) AS hours"
                                + DUE + "GROUP BY s.guard_id ORDER BY missed DESC, late DESC, planned DESC LIMIT 100"))
                .note("Late means checked in more than " + LATE_AFTER_MINUTES + " minutes after the shift began.");
    }

    private void patrols(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change started = sql.change(query, "SELECT COUNT(*)" + ROUNDS);
        AnalyticsSql.Change completed = sql.change(query, "SELECT COUNT(*)" + ROUNDS + "AND r.status = 'COMPLETED'");
        report.kpi("rounds", "Rounds started", Unit.COUNT, started, Better.UP, LINK)
                .kpi("completed", "Rounds completed", Unit.PERCENT, AnalyticsSql.percent(completed, started), Better.UP, LINK)
                .kpi("duration", "Average round", Unit.MINUTES,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (r.end_time - r.start_time)) / 60.0)" + ROUNDS), Better.NEITHER, null)
                .kpi("scans", "Checkpoint tags scanned", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*) FROM manacommunity.patrol_log p WHERE p.community_id = :communityId"
                                + " AND p.scanned_at >= :from AND p.scanned_at < :to"), Better.UP, LINK)
                .kpi("skipped", "Checkpoints skipped", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + STOPS + "AND t.status = 'SKIPPED'"), Better.DOWN, LINK)
                .attention("unfinished", "Rounds started over 6 hours ago and not finished",
                        sql.number(query, "SELECT COUNT(*)" + ALL_ROUNDS
                                + "AND r.status = 'IN_PROGRESS' AND r.start_time < LOCALTIMESTAMP - INTERVAL '6' HOUR"), Severity.WARNING, LINK)
                .chart("trend", "Rounds started and completed", ChartType.LINE, Unit.COUNT, List.of("Started", "Completed"),
                        sql.trend(query,
                                "SELECT CAST(r.start_time AS DATE), COUNT(*)" + ROUNDS + "GROUP BY CAST(r.start_time AS DATE)",
                                "SELECT CAST(r.start_time AS DATE), COUNT(*)" + ROUNDS
                                        + "AND r.status = 'COMPLETED' GROUP BY CAST(r.start_time AS DATE)"))
                .chart("hours", "When rounds start", ChartType.BAR, Unit.COUNT, "Rounds",
                        HourOfDay.points(sql, query, "SELECT EXTRACT(HOUR FROM r.start_time), COUNT(*)" + ROUNDS
                                + "GROUP BY EXTRACT(HOUR FROM r.start_time)"))
                .table("checkpoints", "Checkpoints on rounds",
                        List.of(Column.text("checkpoint", "Checkpoint"), new Column("visited", "Visited", Unit.COUNT),
                                new Column("skipped", "Skipped", Unit.COUNT)),
                        sql.rows(query, "SELECT t.checkpoint_name AS checkpoint,"
                                + " SUM(CASE WHEN t.status = 'COMPLETED' THEN 1 ELSE 0 END) AS visited,"
                                + " SUM(CASE WHEN t.status = 'SKIPPED' THEN 1 ELSE 0 END) AS skipped" + STOPS
                                + "GROUP BY t.checkpoint_name ORDER BY skipped DESC, visited DESC LIMIT 100"))
                .note("A checkpoint is counted as skipped only when the guard marked it so.");
    }

    private void handovers(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change written = sql.change(query, "SELECT COUNT(*)" + HANDOVERS);
        AnalyticsSql.Change accepted = sql.change(query, "SELECT COUNT(*)" + HANDOVERS + "AND h.status = 'ACKNOWLEDGED'");
        report.kpi("written", "Handovers written", Unit.COUNT, written, Better.UP, HANDOVER_LINK)
                .kpi("accepted", "Accepted by the next shift", Unit.PERCENT, AnalyticsSql.percent(accepted, written), Better.UP, HANDOVER_LINK)
                .kpi("items", "Items passed on", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + ITEMS), Better.NEITHER, HANDOVER_LINK)
                .kpi("diary", "Diary entries", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + DIARY), Better.UP, HANDOVER_LINK)
                .attention("not-accepted", "Handovers from earlier days nobody has accepted",
                        sql.number(query, "SELECT COUNT(*)" + HANDOVERS + "AND h.status = 'PENDING' AND h.shift_date < CURRENT_DATE"),
                        Severity.WARNING, HANDOVER_LINK)
                .chart("trend", "Handovers written and accepted", ChartType.LINE, Unit.COUNT, List.of("Written", "Accepted"),
                        sql.trend(query,
                                "SELECT h.shift_date, COUNT(*)" + HANDOVERS + "GROUP BY h.shift_date",
                                "SELECT h.shift_date, COUNT(*)" + HANDOVERS + "AND h.status = 'ACKNOWLEDGED' GROUP BY h.shift_date"))
                .chart("shifts", "Handovers by shift", ChartType.BAR, Unit.COUNT, "Handovers",
                        sql.points(query, "SELECT h.shift_type, COUNT(*)" + HANDOVERS + "GROUP BY h.shift_type ORDER BY 2 DESC"))
                .chart("item-types", "Items passed on by type", ChartType.BAR, Unit.COUNT, "Items",
                        sql.points(query, "SELECT i.category, COUNT(*)" + ITEMS + "GROUP BY i.category ORDER BY 2 DESC LIMIT 10"))
                .chart("diary-types", "Diary entries by type", ChartType.BAR, Unit.COUNT, "Entries",
                        sql.points(query, "SELECT d.category, COUNT(*)" + DIARY + "GROUP BY d.category ORDER BY 2 DESC LIMIT 10"))
                .note("The time a handover was accepted is not recorded, so how long it took cannot be shown.");
    }

    private void incidents(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("reported", "Incidents reported", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + REPORTED), Better.DOWN, LINK)
                .kpi("closed", "Incidents closed", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + CLOSED), Better.UP, LINK)
                .kpi("open", "Open now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + INCIDENTS + "AND " + STILL_OPEN), LINK)
                .kpi("close-time", "Average time to close", Unit.HOURS,
                        sql.change(query, "SELECT AVG(" + HOURS_TO_CLOSE + ")" + CLOSED), Better.DOWN, null)
                .attention("old", "Incidents open for over 3 days",
                        sql.number(query, "SELECT COUNT(*)" + INCIDENTS + "AND " + STILL_OPEN
                                + " AND i.created_at < LOCALTIMESTAMP - INTERVAL '3' DAY"), Severity.WARNING, LINK)
                .chart("trend", "Incidents reported and closed", ChartType.LINE, Unit.COUNT, List.of("Reported", "Closed"),
                        sql.trend(query,
                                "SELECT CAST(i.created_at AS DATE), COUNT(*)" + REPORTED + "GROUP BY CAST(i.created_at AS DATE)",
                                "SELECT CAST(i.resolved_at AS DATE), COUNT(*)" + CLOSED + "GROUP BY CAST(i.resolved_at AS DATE)"))
                .chart("priority", "Priority of incidents reported", ChartType.DONUT, Unit.COUNT, "Incidents",
                        sql.points(query, "SELECT i.priority, COUNT(*)" + REPORTED + "GROUP BY i.priority ORDER BY 2 DESC"))
                .chart("places", "Where incidents happen", ChartType.BAR, Unit.COUNT, "Incidents",
                        sql.points(query, "SELECT i.location, COUNT(*)" + REPORTED
                                + "AND i.location IS NOT NULL AND i.location <> '' GROUP BY i.location ORDER BY 2 DESC LIMIT 10"))
                .table("types", "Incidents by type",
                        List.of(Column.text("type", "Type"), new Column("reported", "Reported", Unit.COUNT),
                                new Column("still_open", "Still open", Unit.COUNT), new Column("hours", "Average time to close", Unit.HOURS)),
                        sql.rows(query, "SELECT i.type AS type, COUNT(*) AS reported,"
                                + " SUM(CASE WHEN " + STILL_OPEN + " THEN 1 ELSE 0 END) AS still_open,"
                                + " ROUND(AVG(" + HOURS_TO_CLOSE + "), 1) AS hours" + REPORTED
                                + "GROUP BY i.type ORDER BY reported DESC LIMIT 100"));
    }
}
