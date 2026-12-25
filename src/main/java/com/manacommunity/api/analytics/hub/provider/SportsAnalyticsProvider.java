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
 * Community sports: events, registrations, tournament matches, player auctions and open-play sessions.
 * Dead/unpopulated tables and flags (coaching batches, vendor court bookings, auction retained/innings,
 * karate attendance counts, open-play confirmation flag) are omitted so figures remain truthful.
 */
@Component
@RequiredArgsConstructor
public class SportsAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "sports", "Sports", "Lifestyle",
            "Sports events, registrations, tournaments, auctions and open play",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_SPORTS),
            List.of(
                    PermissionConstants.VIEW_SPORTS_ANALYTICS,
                    PermissionConstants.CREATE_EDIT_SPORTS_MAIN),
            List.of(
                    new Page("overview", "Overview", "Events, player registrations, matches and open play"),
                    new Page("registrations", "Registrations", "Approvals, match formats and external entries"),
                    new Page("tournaments", "Tournaments and matches", "Match completion, durations and results"),
                    new Page("auctions", "Auctions and open play", "Player draft spend, team purses and open-play demand")));

    private static final String EVENTS = " FROM manacommunity.sports_event e WHERE e.community_id = :communityId ";
    private static final String REGS = " FROM manacommunity.sports_event_registration r WHERE r.community_id = :communityId ";
    private static final String REGS_PERIOD = REGS + "AND r.registered_at >= :from AND r.registered_at < :to ";
    private static final String MATCHES = " FROM manacommunity.sports_tournament_match m WHERE m.community_id = :communityId ";
    private static final String MATCHES_PERIOD = MATCHES + "AND m.scheduled_at >= :from AND m.scheduled_at < :to ";
    private static final String AUCTION_CONFIGS = " FROM manacommunity.sports_auction_config c WHERE c.community_id = :communityId ";
    private static final String AUCTION_PLAYERS = " FROM manacommunity.sports_auction_player p WHERE p.community_id = :communityId ";
    private static final String OPEN_PLAY = " FROM manacommunity.open_play_session o WHERE o.community_id = :communityId ";
    private static final String OPEN_PLAY_PERIOD = OPEN_PLAY + "AND o.created_at >= :from AND o.created_at < :to ";

    private static final String LINK = "/sports";
    private static final String ADMIN_LINK = "/sports-admin";
    private static final String OPS_LINK = "/sports-ops";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "registrations" -> registrations(query, report);
            case "tournaments" -> tournaments(query, report);
            case "auctions" -> auctions(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("events", "Live sports events", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + EVENTS + "AND e.status = 'LIVE'"), LINK)
                .kpi("registrations", "Player registrations", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REGS_PERIOD + "AND r.status <> 'WITHDRAWN'"), Better.UP, ADMIN_LINK)
                .kpi("matches", "Matches completed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + MATCHES
                                + "AND m.status = 'COMPLETED' AND m.completed_at >= :from AND m.completed_at < :to"),
                        Better.UP, OPS_LINK)
                .kpi("open-play", "Open-play sessions", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + OPEN_PLAY_PERIOD + "AND o.status <> 'CANCELLED'"),
                        Better.UP, LINK)
                .attention("pending-regs", "Registrations waiting for admin review",
                        sql.number(query, "SELECT COUNT(*)" + REGS + "AND r.status = 'PENDING'"),
                        Severity.WARNING, ADMIN_LINK)
                .chart("trend", "Registrations and matches", ChartType.LINE, Unit.COUNT,
                        List.of("Registrations", "Matches completed"),
                        sql.trend(query,
                                "SELECT CAST(r.registered_at AS DATE), COUNT(*)" + REGS_PERIOD
                                        + "AND r.status <> 'WITHDRAWN' GROUP BY CAST(r.registered_at AS DATE)",
                                "SELECT CAST(m.completed_at AS DATE), COUNT(*)" + MATCHES
                                        + "AND m.status = 'COMPLETED' AND m.completed_at >= :from AND m.completed_at < :to"
                                        + " GROUP BY CAST(m.completed_at AS DATE)"))
                .chart("reg-status", "Registration status", ChartType.DONUT, Unit.COUNT, "Registrations",
                        sql.points(query, "SELECT r.status, COUNT(*)" + REGS_PERIOD + "GROUP BY r.status ORDER BY 2 DESC"))
                .chart("match-status", "Matches by status", ChartType.BAR, Unit.COUNT, "Matches",
                        sql.points(query, "SELECT m.status, COUNT(*)" + MATCHES_PERIOD + "GROUP BY m.status ORDER BY 2 DESC"));
    }

    private void registrations(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("total", "Registrations received", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REGS_PERIOD), Better.UP, ADMIN_LINK)
                .kpi("confirmed", "Registered or confirmed", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REGS_PERIOD
                                + "AND r.status IN ('REGISTERED', 'CONFIRMED')"), Better.UP, ADMIN_LINK)
                .kpi("pending", "Pending review", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + REGS + "AND r.status = 'PENDING'"), ADMIN_LINK)
                .kpi("external", "External guests", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + REGS_PERIOD + "AND r.is_external_guest = TRUE"),
                        Better.NEITHER, ADMIN_LINK)
                .kpi("partner-needed", "Looking for partner", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + REGS + "AND r.looking_for_partner = TRUE AND r.status <> 'WITHDRAWN'"),
                        LINK)
                .chart("by-format", "Registrations by match format", ChartType.BAR, Unit.COUNT, "Registrations",
                        sql.points(query, "SELECT COALESCE(r.match_type, 'Unspecified'), COUNT(*)" + REGS_PERIOD
                                + "GROUP BY COALESCE(r.match_type, 'Unspecified') ORDER BY 2 DESC"))
                .chart("by-source", "Registration channel", ChartType.DONUT, Unit.COUNT, "Registrations",
                        sql.points(query, "SELECT COALESCE(r.registration_source, 'MANA_NATIVE'), COUNT(*)" + REGS_PERIOD
                                + "GROUP BY COALESCE(r.registration_source, 'MANA_NATIVE') ORDER BY 2 DESC"))
                .table("by-event", "Registrations by event",
                        List.of(Column.text("event", "Event"),
                                new Column("total", "Total", Unit.COUNT),
                                new Column("confirmed", "Confirmed", Unit.COUNT),
                                new Column("pending", "Pending", Unit.COUNT)),
                        sql.rows(query, "SELECT e.name AS event, COUNT(*) AS total,"
                                + " SUM(CASE WHEN r.status IN ('REGISTERED', 'CONFIRMED') THEN 1 ELSE 0 END) AS confirmed,"
                                + " SUM(CASE WHEN r.status = 'PENDING' THEN 1 ELSE 0 END) AS pending"
                                + " FROM manacommunity.sports_event_registration r"
                                + " JOIN manacommunity.sports_event e ON e.id = r.event_id"
                                + " WHERE r.community_id = :communityId AND r.registered_at >= :from AND r.registered_at < :to"
                                + " GROUP BY e.id, e.name ORDER BY total DESC LIMIT 100"));
    }

    private void tournaments(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change scheduled = sql.change(query,
                "SELECT COUNT(*)" + MATCHES_PERIOD + "AND m.status <> 'CANCELLED'");
        AnalyticsSql.Change completed = sql.change(query,
                "SELECT COUNT(*)" + MATCHES + "AND m.status = 'COMPLETED' AND m.completed_at >= :from AND m.completed_at < :to");
        report.kpi("tournaments", "Live tournaments", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.sports_tournament t"
                                + " WHERE t.community_id = :communityId AND t.registration_status = 'LIVE'"), OPS_LINK)
                .kpi("scheduled", "Matches scheduled", Unit.COUNT, scheduled, Better.UP, OPS_LINK)
                .kpi("completed", "Matches completed", Unit.COUNT, completed, Better.UP, OPS_LINK)
                .kpi("cancelled", "Matches cancelled", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + MATCHES_PERIOD + "AND m.status = 'CANCELLED'"),
                        Better.DOWN, OPS_LINK)
                .kpi("avg-duration", "Average match length", Unit.MINUTES,
                        sql.change(query, "SELECT AVG(m.duration_minutes)" + MATCHES
                                + "AND m.status = 'COMPLETED' AND m.duration_minutes IS NOT NULL"
                                + " AND m.completed_at >= :from AND m.completed_at < :to"),
                        Better.NEITHER, null)
                .chart("rounds", "Matches by round", ChartType.BAR, Unit.COUNT, "Matches",
                        sql.points(query, "SELECT COALESCE(m.round, 'UNSPECIFIED'), COUNT(*)" + MATCHES_PERIOD
                                + "GROUP BY COALESCE(m.round, 'UNSPECIFIED') ORDER BY 2 DESC"))
                .chart("results", "Completed match outcomes", ChartType.DONUT, Unit.COUNT, "Matches",
                        sql.points(query, "SELECT COALESCE(m.result_type, 'WIN'), COUNT(*)" + MATCHES
                                + "AND m.status = 'COMPLETED' AND m.completed_at >= :from AND m.completed_at < :to"
                                + " GROUP BY COALESCE(m.result_type, 'WIN') ORDER BY 2 DESC"))
                .table("recent-results", "Completed matches",
                        List.of(Column.text("round", "Round"), Column.text("winner", "Winner"),
                                Column.text("margin", "Margin"), Column.text("result", "Result")),
                        sql.rows(query, "SELECT COALESCE(m.round, 'Match') AS round,"
                                + " COALESCE(m.winner_name, 'TBD') AS winner,"
                                + " COALESCE(m.win_margin, '-') AS margin,"
                                + " COALESCE(m.result_type, 'WIN') AS result"
                                + MATCHES + "AND m.status = 'COMPLETED'"
                                + " AND m.completed_at >= :from AND m.completed_at < :to"
                                + " ORDER BY m.completed_at DESC LIMIT 100"));
    }

    private void auctions(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("auctions", "Active or live auctions", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + AUCTION_CONFIGS
                                + "AND c.status IN ('ACTIVE', 'LIVE')"), ADMIN_LINK)
                .kpi("sold-players", "Players sold", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + AUCTION_PLAYERS
                                + "AND p.status = 'SOLD' AND p.sold_at >= :from AND p.sold_at < :to"),
                        Better.UP, ADMIN_LINK)
                .kpi("sold-value", "Auction spend", Unit.CURRENCY,
                        sql.change(query, "SELECT COALESCE(SUM(COALESCE(p.sold_price, 0)), 0)" + AUCTION_PLAYERS
                                + "AND p.status = 'SOLD' AND p.sold_at >= :from AND p.sold_at < :to"),
                        Better.NEITHER, ADMIN_LINK)
                .kpi("open-play-joins", "Open-play sign-ups", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*) FROM manacommunity.open_play_participant op"
                                + " JOIN manacommunity.open_play_session o ON o.id = op.session_id"
                                + " WHERE o.community_id = :communityId AND op.joined_at >= :from AND op.joined_at < :to"),
                        Better.UP, LINK)
                .chart("player-status", "Auction pool status", ChartType.DONUT, Unit.COUNT, "Players",
                        sql.points(query, "SELECT p.status, COUNT(*)" + AUCTION_PLAYERS
                                + "AND p.status <> 'RETAINED' GROUP BY p.status ORDER BY 2 DESC"))
                .chart("open-play-sport", "Open-play sessions by sport", ChartType.BAR, Unit.COUNT, "Sessions",
                        sql.points(query, "SELECT o.sport, COUNT(*)" + OPEN_PLAY_PERIOD + "GROUP BY o.sport ORDER BY 2 DESC"))
                .table("team-budgets", "Auction team purses",
                        List.of(Column.text("team", "Team"),
                                new Column("budget", "Total purse", Unit.CURRENCY),
                                new Column("spent", "Spent", Unit.CURRENCY),
                                new Column("remaining", "Remaining", Unit.CURRENCY)),
                        sql.rows(query, "SELECT tm.team_name AS team, tm.total_budget AS budget,"
                                + " tm.spent AS spent, tm.remaining_budget AS remaining"
                                + " FROM manacommunity.sports_auction_team tm"
                                + " WHERE tm.community_id = :communityId ORDER BY tm.spent DESC LIMIT 100"))
                .note("Coaching batches, vendor bookings, karate attendance, open-play confirmations and auction innings are omitted because current flows do not record them.");
    }
}
