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

/** Meetings, proposals, turnout, resolutions and NOC requests. Votes appear as totals only. */
@Component
@RequiredArgsConstructor
public class GovernanceAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "governance", "Governance", "Community", "Meetings, proposals, turnout, resolutions and NOC requests",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_GOVERNANCE),
            List.of(PermissionConstants.MANAGE_COMMUNITIES),
            List.of(
                    new Page("overview", "Overview", "Governance activity and what is waiting for a decision"),
                    new Page("meetings", "Meetings", "Attendance, proxies and quorum"),
                    new Page("proposals", "Proposals", "What residents propose and how much support it gets"),
                    new Page("voting", "Voting", "Turnout in resolutions and elections"),
                    new Page("resolutions", "Resolutions", "Resolutions passed, rejected and still open"),
                    new Page("noc", "NOC requests", "Requests, decisions and waiting time")));

    /** Approval is hidden below this many votes, so that a result does not give away how someone voted. */
    private static final int MIN_VOTES = 5;

    private static final String MEETINGS = " FROM manacommunity.governance_meeting m WHERE m.community_id = :communityId"
            + " AND m.status <> 'CANCELLED' ";
    private static final String HELD = MEETINGS + "AND m.meeting_date >= :from AND m.meeting_date < :to ";
    private static final String CHECK_INS = " FROM manacommunity.agm_attendance_ledger a WHERE a.community_id = :communityId"
            + " AND a.status = 'CHECKED_IN' AND a.checked_in_at >= :from AND a.checked_in_at < :to ";
    private static final String RAISED = " FROM manacommunity.governance_proposal p WHERE p.community_id = :communityId"
            + " AND p.created_at >= :from AND p.created_at < :to ";
    private static final String SUPPORT = " FROM manacommunity.governance_proposal_support s WHERE s.community_id = :communityId"
            + " AND s.created_at >= :from AND s.created_at < :to ";
    private static final String VOTES = " FROM manacommunity.governance_resolution_vote v WHERE v.community_id = :communityId"
            + " AND v.cast_at >= :from AND v.cast_at < :to ";
    private static final String RESOLUTIONS = " FROM manacommunity.governance_resolution r WHERE r.community_id = :communityId ";
    private static final String FINALISED = RESOLUTIONS + "AND r.finalized_at >= :from AND r.finalized_at < :to ";
    private static final String PASSED = RESOLUTIONS + "AND r.status = 'PASSED' AND r.passed_on >= :from AND r.passed_on < :to ";
    private static final String NOC = " FROM manacommunity.noc_requests n WHERE n.community_id = :communityId ";
    private static final String NOC_RAISED = NOC + "AND n.created_at >= :from AND n.created_at < :to ";
    private static final String NOC_DECIDED = NOC + "AND n.decided_at >= :from AND n.decided_at < :to ";
    private static final String NOC_PENDING = NOC + "AND n.status = 'PENDING' ";
    private static final String HOURS_TO_DECIDE = "EXTRACT(EPOCH FROM (n.decided_at - n.created_at)) / 3600.0";
    private static final String VOTE_COUNT =
            "(SELECT COUNT(*) FROM manacommunity.governance_resolution_vote v WHERE v.resolution_id = r.id)";
    private static final String APPROVALS_PENDING = "SELECT COUNT(*) FROM manacommunity.governance_committee_approval c"
            + " WHERE c.community_id = :communityId AND c.status = 'PENDING'";

    private static final String MEETINGS_LINK = "/governance/meetings";
    private static final String PROPOSALS_LINK = "/governance/proposals";
    private static final String VOTING_LINK = "/governance/voting";
    private static final String RESOLUTIONS_LINK = "/governance/resolutions";
    private static final String NOC_LINK = "/governance/noc";

    private final AnalyticsSql sql;

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "meetings" -> meetings(query, report);
            case "proposals" -> proposals(query, report);
            case "voting" -> voting(query, report);
            case "resolutions" -> resolutions(query, report);
            case "noc" -> noc(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("meetings", "Meetings", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + HELD), Better.NEITHER, MEETINGS_LINK)
                .kpi("proposals", "Proposals raised", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + RAISED), Better.UP, PROPOSALS_LINK)
                .kpi("passed", "Resolutions passed", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + PASSED), Better.NEITHER, RESOLUTIONS_LINK)
                .kpi("noc", "NOC requests", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + NOC_RAISED), Better.NEITHER, NOC_LINK)
                .kpi("upcoming", "Meetings to come", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + MEETINGS + "AND m.meeting_date > CURRENT_DATE"), MEETINGS_LINK)
                .kpi("approvals", "Committee approvals waiting", Unit.COUNT, sql.number(query, APPROVALS_PENDING), null)
                .attention("noc-late", "NOC requests waiting over 7 days", nocLate(query), Severity.WARNING, NOC_LINK)
                .attention("approvals", "Committee approvals waiting for sign-off",
                        sql.number(query, APPROVALS_PENDING), Severity.INFO, null)
                .attention("open", "Resolutions open for voting",
                        sql.number(query, "SELECT COUNT(*)" + RESOLUTIONS + "AND r.voting_status = 'VOTING_OPEN'"),
                        Severity.INFO, VOTING_LINK)
                .chart("trend", "Proposals and NOC requests", ChartType.LINE, Unit.COUNT, List.of("Proposals", "NOC requests"),
                        sql.trend(query,
                                "SELECT CAST(p.created_at AS DATE), COUNT(*)" + RAISED + "GROUP BY CAST(p.created_at AS DATE)",
                                "SELECT CAST(n.created_at AS DATE), COUNT(*)" + NOC_RAISED + "GROUP BY CAST(n.created_at AS DATE)"));
    }

    private void meetings(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String attended = "(SELECT COUNT(*) FROM manacommunity.agm_attendance_ledger a WHERE a.meeting_id = m.id"
                + " AND a.status = 'CHECKED_IN'";
        report.kpi("meetings", "Meetings", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + HELD), Better.NEITHER, MEETINGS_LINK)
                .kpi("check-ins", "Flats checked in", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + CHECK_INS), Better.UP, MEETINGS_LINK)
                .kpi("proxies", "Checked in by proxy", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(*)" + CHECK_INS + "AND a.attendee_role = 'PROXY'"), Better.NEITHER, MEETINGS_LINK)
                .chart("types", "Meetings by type", ChartType.BAR, Unit.COUNT, "Meetings",
                        sql.points(query, "SELECT m.type, COUNT(*)" + HELD + "GROUP BY m.type ORDER BY 2 DESC"))
                .chart("modes", "How flats attended", ChartType.DONUT, Unit.COUNT, "Flats",
                        sql.points(query, "SELECT a.attendance_mode, COUNT(*)" + CHECK_INS + "GROUP BY a.attendance_mode ORDER BY 2 DESC"))
                .table("meeting-detail", "Attendance by meeting",
                        List.of(Column.text("meeting", "Meeting"), Column.text("held_on", "Date"), Column.text("type", "Type"),
                                new Column("flats", "Flats checked in", Unit.COUNT),
                                new Column("proxies", "By proxy", Unit.COUNT), Column.text("quorum", "Quorum")),
                        sql.rows(query, "SELECT m.title AS meeting, m.meeting_date AS held_on, m.type AS type, "
                                + attended + ") AS flats, " + attended + " AND a.attendee_role = 'PROXY') AS proxies,"
                                + " CASE WHEN m.quorum_met = TRUE THEN 'Reached' WHEN " + attended + ") = 0 THEN 'No check-ins'"
                                + " ELSE 'Not reached' END AS quorum" + HELD + "ORDER BY m.meeting_date DESC LIMIT 100"))
                .note("Attendance counts flats that checked in, not people who said they would come.");
    }

    private void proposals(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("raised", "Proposals raised", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + RAISED), Better.UP, PROPOSALS_LINK)
                .kpi("support", "Times supported", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + SUPPORT), Better.UP, PROPOSALS_LINK)
                .kpi("supporters", "Residents who supported one", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT s.user_id)" + SUPPORT), Better.UP, PROPOSALS_LINK)
                .chart("trend", "Proposals and support", ChartType.LINE, Unit.COUNT, List.of("Proposals", "Support"),
                        sql.trend(query,
                                "SELECT CAST(p.created_at AS DATE), COUNT(*)" + RAISED + "GROUP BY CAST(p.created_at AS DATE)",
                                "SELECT CAST(s.created_at AS DATE), COUNT(*)" + SUPPORT + "GROUP BY CAST(s.created_at AS DATE)"))
                .chart("categories", "Proposals by category", ChartType.BAR, Unit.COUNT, "Proposals",
                        sql.points(query, "SELECT p.category, COUNT(*)" + RAISED + "GROUP BY p.category ORDER BY 2 DESC"))
                .table("most-supported", "Most supported proposals raised in the period",
                        List.of(Column.text("proposal", "Proposal"), Column.text("category", "Category"),
                                new Column("support", "Supporters", Unit.COUNT)),
                        sql.rows(query, "SELECT p.title AS proposal, p.category AS category,"
                                + " (SELECT COUNT(*) FROM manacommunity.governance_proposal_support s WHERE s.proposal_id = p.id) AS support"
                                + RAISED + "ORDER BY support DESC LIMIT 50"))
                .note("The outcome of a proposal is not recorded, so it is not shown.");
    }

    private void voting(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String flats = "(SELECT COUNT(*) FROM manacommunity.community_flat f WHERE f.community_id = :communityId)";
        report.kpi("votes", "Votes on resolutions", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + VOTES), Better.UP, VOTING_LINK)
                .kpi("flats", "Flats that voted on a resolution", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT v.flat_id)" + VOTES), Better.UP, VOTING_LINK)
                .kpi("registered", "Flats registered in the app", Unit.COUNT, sql.number(query, "SELECT " + flats), null)
                .chart("trend", "Votes on resolutions", ChartType.LINE, Unit.COUNT, "Votes",
                        sql.trend(query, "SELECT CAST(v.cast_at AS DATE), COUNT(*)" + VOTES + "GROUP BY CAST(v.cast_at AS DATE)"))
                .table("resolution-turnout", "Turnout by resolution",
                        List.of(Column.text("resolution", "Resolution"), new Column("votes", "Flats that voted", Unit.COUNT),
                                new Column("turnout", "Share of registered flats", Unit.PERCENT)),
                        sql.rows(query, "SELECT r.title AS resolution, " + VOTE_COUNT + " AS votes, ROUND(" + VOTE_COUNT
                                + " * 100.0 / NULLIF(" + flats + ", 0), 1) AS turnout" + RESOLUTIONS
                                + "AND EXISTS (SELECT 1 FROM manacommunity.governance_resolution_vote v WHERE v.resolution_id = r.id"
                                + " AND v.cast_at >= :from AND v.cast_at < :to) ORDER BY votes DESC LIMIT 100"))
                .table("elections", "Elections with voting in the period",
                        List.of(Column.text("post", "Position"), Column.text("status", "Status"),
                                new Column("candidates", "Candidates", Unit.COUNT), new Column("ballots", "Ballots cast", Unit.COUNT)),
                        sql.rows(query, "SELECT p.title AS post, e.status AS status,"
                                + " (SELECT COUNT(*) FROM manacommunity.election_nominations n WHERE n.election_id = e.id) AS candidates,"
                                + " (SELECT COUNT(*) FROM manacommunity.election_votes v WHERE v.election_id = e.id)"
                                + " + (SELECT COUNT(*) FROM manacommunity.election_secret_ballots b WHERE b.election_id = e.id) AS ballots"
                                + " FROM manacommunity.committee_elections e"
                                + " JOIN manacommunity.committee_positions p ON p.id = e.position_id"
                                + " WHERE e.community_id = :communityId AND e.voting_start < :to AND e.voting_end >= :from"
                                + " ORDER BY e.voting_start DESC LIMIT 100"))
                .note("Turnout is measured against flats registered in the app, which may be fewer than all flats.")
                .note("Only totals are shown, never who voted or for whom.");
    }

    private void resolutions(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change finalised = sql.change(query, "SELECT COUNT(*)" + FINALISED);
        AnalyticsSql.Change passedByVote = sql.change(query, "SELECT COUNT(*)" + FINALISED + "AND r.voting_status = 'PASSED'");
        report.kpi("passed", "Resolutions passed", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + PASSED), Better.NEITHER, RESOLUTIONS_LINK)
                .kpi("finalised", "Votes finalised", Unit.COUNT, finalised, Better.NEITHER, RESOLUTIONS_LINK)
                .kpi("pass-rate", "Finalised votes that passed", Unit.PERCENT,
                        AnalyticsSql.percent(passedByVote, finalised), Better.NEITHER, null)
                .kpi("open", "Open for voting now", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(*)" + RESOLUTIONS + "AND r.voting_status = 'VOTING_OPEN'"), VOTING_LINK)
                .chart("outcome", "Outcome of finalised votes", ChartType.DONUT, Unit.COUNT, "Resolutions",
                        sql.points(query, "SELECT r.voting_status, COUNT(*)" + FINALISED + "GROUP BY r.voting_status ORDER BY 2 DESC"))
                .chart("types", "Finalised votes by type", ChartType.BAR, Unit.COUNT, "Resolutions",
                        sql.points(query, "SELECT r.resolution_type, COUNT(*)" + FINALISED + "GROUP BY r.resolution_type ORDER BY 2 DESC"))
                .table("results", "Finalised votes",
                        List.of(Column.text("resolution", "Resolution"), Column.text("outcome", "Outcome"),
                                new Column("needed", "Approval needed", Unit.PERCENT),
                                new Column("approval", "Approval", Unit.PERCENT)),
                        sql.rows(query, "SELECT r.title AS resolution, r.voting_status AS outcome, r.threshold_pct AS needed,"
                                + " CASE WHEN " + VOTE_COUNT + " >= " + MIN_VOTES + " THEN r.approval_pct END AS approval"
                                + FINALISED + "ORDER BY r.finalized_at DESC LIMIT 100"))
                .note("Approval is left blank when fewer than " + MIN_VOTES + " flats voted.");
    }

    private void noc(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("raised", "Requests raised", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + NOC_RAISED), Better.NEITHER, NOC_LINK)
                .kpi("decided", "Requests decided", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + NOC_DECIDED), Better.UP, NOC_LINK)
                .kpi("pending", "Waiting now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + NOC_PENDING), NOC_LINK)
                .kpi("time", "Average time to decide", Unit.HOURS,
                        sql.change(query, "SELECT AVG(" + HOURS_TO_DECIDE + ")" + NOC_DECIDED), Better.DOWN, null)
                .attention("late", "Requests waiting over 7 days", nocLate(query), Severity.WARNING, NOC_LINK)
                .chart("trend", "Raised and decided", ChartType.LINE, Unit.COUNT, List.of("Raised", "Decided"),
                        sql.trend(query,
                                "SELECT CAST(n.created_at AS DATE), COUNT(*)" + NOC_RAISED + "GROUP BY CAST(n.created_at AS DATE)",
                                "SELECT CAST(n.decided_at AS DATE), COUNT(*)" + NOC_DECIDED + "GROUP BY CAST(n.decided_at AS DATE)"))
                .chart("status", "Status of requests raised", ChartType.DONUT, Unit.COUNT, "Requests",
                        sql.points(query, "SELECT n.status, COUNT(*)" + NOC_RAISED + "GROUP BY n.status ORDER BY 2 DESC"))
                .table("types", "Requests raised by type",
                        List.of(Column.text("type", "Type"), new Column("raised", "Raised", Unit.COUNT),
                                new Column("pending", "Waiting", Unit.COUNT),
                                new Column("hours", "Average time to decide", Unit.HOURS)),
                        sql.rows(query, "SELECT n.noc_type AS type, COUNT(*) AS raised,"
                                + " SUM(CASE WHEN n.status = 'PENDING' THEN 1 ELSE 0 END) AS pending,"
                                + " ROUND(AVG(" + HOURS_TO_DECIDE + "), 1) AS hours"
                                + NOC_RAISED + "GROUP BY n.noc_type ORDER BY raised DESC LIMIT 100"));
    }

    private java.math.BigDecimal nocLate(AnalyticsQuery query) {
        return sql.number(query, "SELECT COUNT(*)" + NOC_PENDING + "AND n.created_at < LOCALTIMESTAMP - INTERVAL '7' DAY");
    }
}
