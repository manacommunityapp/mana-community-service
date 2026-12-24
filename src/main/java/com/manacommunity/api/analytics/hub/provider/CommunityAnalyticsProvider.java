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

/** Who lives in the society: accounts, households, owners and tenants, moves, identity checks and onboarding. */
@Component
@RequiredArgsConstructor
public class CommunityAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "community", "Residents and homes", "Community", "Accounts, households, moves, identity checks and onboarding",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_COMMUNITY_MGMT, ModuleConstants.MODULE_ADMIN_HUB),
            List.of(PermissionConstants.VERIFY_KYC, PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("overview", "Overview", "Accounts in the society and new joiners"),
                    new Page("households", "Households", "Flats registered in the app and people linked to them"),
                    new Page("occupancy", "Owners and tenants", "Which flats have an owner or a tenant registered"),
                    new Page("moves", "Moves", "Move-in and move-out slots booked"),
                    new Page("verification", "Identity checks", "Checks waiting, decided and about to expire"),
                    new Page("onboarding", "Onboarding", "Moving the society's records into the app")));

    private static final String ACCOUNTS = " FROM manacommunity.app_user u WHERE u.community_id = :communityId ";
    private static final String JOINED = ACCOUNTS + "AND u.created_at >= :from AND u.created_at < :to ";
    private static final String AWAITING = ACCOUNTS + "AND u.is_active = TRUE AND UPPER(u.kyc_status) = 'PENDING' ";
    private static final String OCCUPANCY = "CASE WHEN UPPER(u.occupancy_status) LIKE '%TENANT%' THEN 'Tenant'"
            + " WHEN UPPER(u.occupancy_status) LIKE '%OWNER%' THEN 'Owner'"
            + " WHEN UPPER(u.occupancy_status) LIKE '%FAMILY%' THEN 'Family member'"
            + " WHEN UPPER(u.occupancy_status) LIKE '%STAFF%' THEN 'Staff' ELSE 'Other or not set' END";

    /** One row for each registered flat, with the people linked to it whose access was not withdrawn. */
    private static final String FLATS = " FROM (SELECT f.id, f.tower_block AS tower,"
            + " (SELECT COUNT(*) FROM manacommunity.flat_membership m WHERE m.flat_id = f.id"
            + " AND m.app_access_status <> 'REVOKED') AS members,"
            + " (SELECT COUNT(*) FROM manacommunity.flat_membership m WHERE m.flat_id = f.id"
            + " AND m.app_access_status <> 'REVOKED' AND m.resident_type = 'TENANT') AS tenants,"
            + " (SELECT COUNT(*) FROM manacommunity.flat_membership m WHERE m.flat_id = f.id"
            + " AND m.app_access_status <> 'REVOKED' AND m.resident_type = 'OWNER') AS owners,"
            + " (SELECT COUNT(*) FROM manacommunity.flat_dependent_member d WHERE d.flat_id = f.id"
            + " AND d.status = 'ACTIVE') AS dependents"
            + " FROM manacommunity.community_flat f WHERE f.community_id = :communityId) h ";
    private static final String RENTED = "h.tenants > 0";
    private static final String OWNER_ONLY = "h.tenants = 0 AND h.owners > 0";
    private static final String NEITHER = "h.tenants = 0 AND h.owners = 0";

    private static final String MOVES = " FROM manacommunity.move_slots s WHERE s.community_id = :communityId"
            + " AND s.status NOT IN ('CANCELLED', 'REJECTED') ";
    private static final String MOVES_IN_PERIOD = MOVES + "AND s.slot_date >= :from AND s.slot_date < :to ";
    private static final String MOVES_AHEAD = MOVES + "AND s.slot_date >= CURRENT_DATE"
            + " AND s.slot_date < CURRENT_DATE + INTERVAL '7' DAY ";

    private static final String CHECKS = " FROM manacommunity.kyc_verification_requests k WHERE k.community_id = :communityId ";
    private static final String CHECKS_RAISED = CHECKS + "AND k.created_at >= :from AND k.created_at < :to ";
    private static final String CHECKS_APPROVED = CHECKS + "AND k.verified_at >= :from AND k.verified_at < :to ";
    private static final String CHECKS_WAITING = CHECKS + "AND k.status = 'PENDING' ";

    private static final String STEPS = " FROM manacommunity.community_migration_milestone m"
            + " JOIN manacommunity.community_migration_project p ON p.id = m.project_id WHERE p.community_id = :communityId ";
    private static final String STEPS_LATE = STEPS + "AND m.status <> 'COMPLETED' AND m.due_at < LOCALTIMESTAMP ";
    /** The latest file for each kind of record; earlier attempts at the same file are not counted again. */
    private static final String IMPORTS = " FROM manacommunity.community_migration_import_batch b WHERE b.id IN"
            + " (SELECT MAX(x.id) FROM manacommunity.community_migration_import_batch x"
            + " JOIN manacommunity.community_migration_project p ON p.id = x.project_id"
            + " WHERE p.community_id = :communityId GROUP BY x.project_id, x.module_key) ";

    private static final String ACCOUNTS_LINK = "/admin";
    private static final String MOVES_LINK = "/tenancy/workflows";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "households" -> households(query, report);
            case "occupancy" -> occupancy(query, report);
            case "moves" -> moves(query, report);
            case "verification" -> verification(query, report);
            case "onboarding" -> onboarding(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("active", "Active accounts", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + ACCOUNTS + "AND u.is_active = TRUE"), ACCOUNTS_LINK)
                .kpi("joined", "New accounts", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + JOINED), Better.UP, ACCOUNTS_LINK)
                .kpi("awaiting", "Waiting for approval", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + AWAITING), ACCOUNTS_LINK)
                .kpi("off", "Switched off", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + ACCOUNTS + "AND u.is_active = FALSE"), ACCOUNTS_LINK)
                .attention("awaiting", "Accounts waiting for approval over 3 days",
                        sql.number(query, "SELECT COUNT(*)" + AWAITING + "AND u.updated_at < LOCALTIMESTAMP - INTERVAL '3' DAY"),
                        Severity.WARNING, ACCOUNTS_LINK)
                .chart("trend", "New accounts", ChartType.LINE, Unit.COUNT, "Accounts",
                        sql.trend(query, "SELECT CAST(u.created_at AS DATE), COUNT(*)" + JOINED + "GROUP BY CAST(u.created_at AS DATE)"))
                .chart("occupancy", "Active accounts by type", ChartType.DONUT, Unit.COUNT, "Accounts",
                        sql.points(query, "SELECT a.kind, COUNT(*) FROM (SELECT " + OCCUPANCY + " AS kind" + ACCOUNTS
                                + "AND u.is_active = TRUE) a GROUP BY a.kind ORDER BY 2 DESC"))
                .note("An account is counted in the society its owner has selected now.");
    }

    private void households(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("flats", "Flats registered in the app", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + FLATS), null)
                .kpi("with-people", "Flats with someone linked", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + FLATS + "WHERE h.members > 0"), null)
                .kpi("people", "Adults linked to a flat", Unit.COUNT, sql.number(query, "SELECT COALESCE(SUM(h.members), 0)" + FLATS), null)
                .kpi("dependents", "Children and dependents", Unit.COUNT,
                        sql.number(query, "SELECT COALESCE(SUM(h.dependents), 0)" + FLATS), null)
                .chart("size", "People in each flat", ChartType.BAR, Unit.COUNT, "Flats",
                        sql.points(query, "SELECT s.size_group, COUNT(*) FROM (SELECT CASE"
                                + " WHEN h.members + h.dependents >= 5 THEN '5 or more'"
                                + " ELSE CONCAT(h.members + h.dependents, '') END AS size_group" + FLATS
                                + ") s GROUP BY s.size_group ORDER BY s.size_group"))
                .table("towers", "Households by tower",
                        List.of(Column.text("tower", "Tower"), new Column("flats", "Flats", Unit.COUNT),
                                new Column("linked", "With someone linked", Unit.COUNT),
                                new Column("adults", "Adults", Unit.COUNT), new Column("dependents", "Dependents", Unit.COUNT)),
                        sql.rows(query, "SELECT h.tower AS tower, COUNT(*) AS flats,"
                                + " SUM(CASE WHEN h.members > 0 THEN 1 ELSE 0 END) AS linked, SUM(h.members) AS adults,"
                                + " SUM(h.dependents) AS dependents" + FLATS + "GROUP BY h.tower ORDER BY h.tower LIMIT 100"))
                .note("Only flats registered in the app are counted, which may be fewer than all flats.");
    }

    private void occupancy(AnalyticsQuery query, AnalyticsReport.Builder report) {
        java.math.BigDecimal flats = sql.number(query, "SELECT COUNT(*)" + FLATS);
        java.math.BigDecimal rented = sql.number(query, "SELECT COUNT(*)" + FLATS + "WHERE " + RENTED);
        String joined = " FROM manacommunity.flat_membership m JOIN manacommunity.community_flat f ON f.id = m.flat_id"
                + " WHERE f.community_id = :communityId AND m.created_at >= :from AND m.created_at < :to ";
        report.kpi("rented", "Flats with a tenant", Unit.COUNT, rented, null)
                .kpi("owner", "Flats with an owner and no tenant", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + FLATS + "WHERE " + OWNER_ONLY), null)
                .kpi("neither", "Flats with neither registered", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + FLATS + "WHERE " + NEITHER), null)
                .kpi("rented-share", "Share with a tenant", Unit.PERCENT, AnalyticsSql.percent(rented, flats), null)
                .chart("joined", "People newly linked to a flat", ChartType.BAR, Unit.COUNT, "People",
                        sql.points(query, "SELECT m.resident_type, COUNT(*)" + joined + "GROUP BY m.resident_type ORDER BY 2 DESC"))
                .table("towers", "By tower",
                        List.of(Column.text("tower", "Tower"), new Column("rented", "Tenant", Unit.COUNT),
                                new Column("owned", "Owner, no tenant", Unit.COUNT), new Column("neither", "Neither", Unit.COUNT)),
                        sql.rows(query, "SELECT h.tower AS tower, SUM(CASE WHEN " + RENTED + " THEN 1 ELSE 0 END) AS rented,"
                                + " SUM(CASE WHEN " + OWNER_ONLY + " THEN 1 ELSE 0 END) AS owned,"
                                + " SUM(CASE WHEN " + NEITHER + " THEN 1 ELSE 0 END) AS neither"
                                + FLATS + "GROUP BY h.tower ORDER BY h.tower LIMIT 100"))
                .note("A flat with nobody registered is not necessarily empty: vacant flats are not recorded.");
    }

    private void moves(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("in", "Move-ins", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + MOVES_IN_PERIOD + "AND s.slot_type = 'MOVE_IN'"), Better.NEITHER, MOVES_LINK)
                .kpi("out", "Move-outs", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + MOVES_IN_PERIOD + "AND s.slot_type = 'MOVE_OUT'"), Better.NEITHER, MOVES_LINK)
                .kpi("ahead", "In the next 7 days", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + MOVES_AHEAD), MOVES_LINK)
                .attention("no-pass", "Moves in the next 7 days without a gate pass",
                        sql.number(query, "SELECT COUNT(*)" + MOVES_AHEAD + "AND s.gate_pass_issued = FALSE"), Severity.WARNING, MOVES_LINK)
                .chart("trend", "Moves by day", ChartType.LINE, Unit.COUNT, List.of("Move-ins", "Move-outs"),
                        sql.trend(query,
                                "SELECT s.slot_date, COUNT(*)" + MOVES_IN_PERIOD + "AND s.slot_type = 'MOVE_IN' GROUP BY s.slot_date",
                                "SELECT s.slot_date, COUNT(*)" + MOVES_IN_PERIOD + "AND s.slot_type = 'MOVE_OUT' GROUP BY s.slot_date"))
                .table("towers", "Moves by tower",
                        List.of(Column.text("tower", "Tower"), new Column("arrivals", "Move-ins", Unit.COUNT),
                                new Column("departures", "Move-outs", Unit.COUNT)),
                        sql.rows(query, "SELECT s.tower_name AS tower,"
                                + " SUM(CASE WHEN s.slot_type = 'MOVE_IN' THEN 1 ELSE 0 END) AS arrivals,"
                                + " SUM(CASE WHEN s.slot_type = 'MOVE_OUT' THEN 1 ELSE 0 END) AS departures"
                                + MOVES_IN_PERIOD + "GROUP BY s.tower_name ORDER BY s.tower_name LIMIT 100"))
                .note("Counts slots booked for a day. Whether the move took place is not recorded.");
    }

    private void verification(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("raised", "Checks started", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + CHECKS_RAISED), Better.NEITHER, null)
                .kpi("approved", "Checks approved", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + CHECKS_APPROVED), Better.UP, null)
                .kpi("waiting", "Waiting for review", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + CHECKS_WAITING), null)
                .kpi("time", "Average time to approve", Unit.HOURS,
                        sql.change(query, "SELECT AVG(EXTRACT(EPOCH FROM (k.verified_at - k.created_at)) / 3600.0)" + CHECKS_APPROVED),
                        Better.DOWN, null)
                .attention("late", "Checks waiting for review over 3 days",
                        sql.number(query, "SELECT COUNT(*)" + CHECKS_WAITING + "AND k.created_at < LOCALTIMESTAMP - INTERVAL '3' DAY"),
                        Severity.WARNING, null)
                .attention("expiring", "Approved checks that expire within 30 days",
                        sql.number(query, "SELECT COUNT(*)" + CHECKS + "AND k.status = 'VERIFIED' AND k.expires_at >= LOCALTIMESTAMP"
                                + " AND k.expires_at < LOCALTIMESTAMP + INTERVAL '30' DAY"), Severity.INFO, null)
                .chart("trend", "Started and approved", ChartType.LINE, Unit.COUNT, List.of("Started", "Approved"),
                        sql.trend(query,
                                "SELECT CAST(k.created_at AS DATE), COUNT(*)" + CHECKS_RAISED + "GROUP BY CAST(k.created_at AS DATE)",
                                "SELECT CAST(k.verified_at AS DATE), COUNT(*)" + CHECKS_APPROVED + "GROUP BY CAST(k.verified_at AS DATE)"))
                .chart("status", "Status of checks started", ChartType.DONUT, Unit.COUNT, "Checks",
                        sql.points(query, "SELECT k.status, COUNT(*)" + CHECKS_RAISED + "GROUP BY k.status ORDER BY 2 DESC"))
                .chart("methods", "How people were checked", ChartType.BAR, Unit.COUNT, "Checks",
                        sql.points(query, "SELECT k.verification_method, COUNT(*)" + CHECKS_RAISED
                                + "GROUP BY k.verification_method ORDER BY 2 DESC"));
    }

    private void onboarding(AnalyticsQuery query, AnalyticsReport.Builder report) {
        java.math.BigDecimal steps = sql.number(query, "SELECT COUNT(*)" + STEPS);
        java.math.BigDecimal done = sql.number(query, "SELECT COUNT(*)" + STEPS + "AND m.status = 'COMPLETED'");
        report.kpi("progress", "Steps completed", Unit.PERCENT, AnalyticsSql.percent(done, steps), null)
                .kpi("left", "Steps left", Unit.COUNT, steps.subtract(done), null)
                .kpi("valid", "Records ready to import", Unit.COUNT,
                        sql.number(query, "SELECT COALESCE(SUM(b.valid_rows), 0)" + IMPORTS), null)
                .kpi("errors", "Records with errors", Unit.COUNT,
                        sql.number(query, "SELECT COALESCE(SUM(b.error_rows), 0)" + IMPORTS), null)
                .attention("late", "Onboarding steps past their due date",
                        sql.number(query, "SELECT COUNT(*)" + STEPS_LATE), Severity.WARNING, null)
                .table("steps", "Steps",
                        List.of(Column.text("step", "Step"), Column.text("state", "Status"), Column.text("due_on", "Due"),
                                Column.text("done_on", "Completed")),
                        sql.rows(query, "SELECT m.title AS step, m.status AS state, CAST(m.due_at AS DATE) AS due_on,"
                                + " CAST(m.completed_at AS DATE) AS done_on" + STEPS + "ORDER BY p.id DESC, m.sequence_no LIMIT 100"))
                .table("imports", "Latest file for each kind of record",
                        List.of(Column.text("module", "Records"), new Column("total", "Rows", Unit.COUNT),
                                new Column("valid", "Valid", Unit.COUNT), new Column("errors", "Errors", Unit.COUNT),
                                new Column("duplicates", "Duplicates", Unit.COUNT)),
                        sql.rows(query, "SELECT b.module_key AS module, b.row_count AS total, b.valid_rows AS valid,"
                                + " b.error_rows AS errors, b.duplicate_rows AS duplicates" + IMPORTS + "ORDER BY b.module_key LIMIT 100"))
                .note("Shows the position now, whatever period is chosen.");
    }
}
