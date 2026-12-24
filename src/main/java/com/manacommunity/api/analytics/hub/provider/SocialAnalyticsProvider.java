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

/** How residents take part: feed, notices, polls, surveys, forum and circles. Never what anyone wrote or voted. */
@Component
@RequiredArgsConstructor
public class SocialAnalyticsProvider implements AnalyticsProvider {

    private static final AnalyticsModule MODULE = new AnalyticsModule(
            "social", "Social and notices", "Community", "Feed, notices, polls, surveys, forum and circles",
            AnalyticsModule.Scope.COMMUNITY,
            List.of(ModuleConstants.MODULE_COMMUNITY_FEED, ModuleConstants.MODULE_NOTICES, ModuleConstants.MODULE_POLLS,
                    ModuleConstants.MODULE_SOCIAL_CIRCLES),
            List.of(PermissionConstants.DELETE_POST, PermissionConstants.CREATE_NOTICE, PermissionConstants.CREATE_POLL),
            List.of(
                    new Page("overview", "Overview", "How many residents take part and what needs a moderator"),
                    new Page("feed", "Feed", "Posts, comments and reactions"),
                    new Page("notices", "Notices", "Notices published, opened and acknowledged"),
                    new Page("polls", "Polls and surveys", "How many people answer"),
                    new Page("forum", "Forum", "Discussions, replies and reports"),
                    new Page("circles", "Circles and kitty parties", "Groups, members and get-togethers")));

    private static final String IN_PERIOD = ".created_at >= :from AND %1$s.created_at < :to ";

    private static final String POSTS = " FROM manacommunity.post p WHERE p.community_id = :communityId"
            + " AND p.is_deleted = FALSE" + during("p");
    private static final String COMMENTS = " FROM manacommunity.post_comment c JOIN manacommunity.post p ON p.id = c.post_id"
            + " WHERE p.community_id = :communityId AND c.is_deleted = FALSE" + during("c");
    private static final String REACTIONS = " FROM manacommunity.post_reaction r JOIN manacommunity.post p ON p.id = r.post_id"
            + " WHERE p.community_id = :communityId" + during("r");
    private static final String LIKES = " FROM manacommunity.post_like l JOIN manacommunity.post p ON p.id = l.post_id"
            + " WHERE p.community_id = :communityId" + during("l");
    private static final String NO_REPLY = " FROM manacommunity.post p WHERE p.community_id = :communityId AND p.is_deleted = FALSE"
            + " AND p.post_type IN ('QUESTION', 'COMPLAINT') AND p.comments_count = 0" + during("p");
    private static final String FEED_REPORTS = "SELECT COUNT(*) FROM manacommunity.content_report r"
            + " WHERE r.community_id = :communityId AND r.status = 'PENDING'";

    private static final String THREADS = " FROM manacommunity.forum_posts f WHERE f.community_id = :communityId" + during("f");
    private static final String REPLIES = " FROM manacommunity.forum_comments c JOIN manacommunity.forum_posts f ON f.id = c.post_id"
            + " WHERE f.community_id = :communityId" + during("c");
    private static final String FORUM_REPORTS = " FROM manacommunity.content_reports r WHERE r.community_id = :communityId ";
    private static final String FORUM_REPORTS_OPEN = "SELECT COUNT(*)" + FORUM_REPORTS + "AND r.status IN ('OPEN', 'ESCALATED')";

    private static final String NOTICES = " FROM manacommunity.notice n WHERE n.community_id = :communityId"
            + " AND n.status NOT IN ('DRAFT', 'SCHEDULED') AND COALESCE(n.scheduled_publish_at, n.created_at) >= :from"
            + " AND COALESCE(n.scheduled_publish_at, n.created_at) < :to ";
    private static final String READS = " FROM manacommunity.notice_read_receipt r JOIN manacommunity.notice n ON n.id = r.notice_id"
            + " WHERE n.community_id = :communityId ";
    private static final String OPENED = READS + "AND r.read_at >= :from AND r.read_at < :to ";
    private static final String ACKNOWLEDGED = READS + "AND r.acknowledged_at >= :from AND r.acknowledged_at < :to ";

    private static final String POLLS = " FROM manacommunity.poll q WHERE q.community_id = :communityId ";
    private static final String POLLS_ADDED = POLLS + "AND q.created_at >= :from AND q.created_at < :to ";
    /** One row for each person and poll. A person may choose several options, and secret polls keep a separate list. */
    private static final String BALLOTS = "SELECT DISTINCT q.id AS poll_id, v.voter_id AS person"
            + " FROM manacommunity.poll_option_vote v JOIN manacommunity.poll q ON q.id = v.poll_id"
            + " WHERE q.community_id = :communityId AND v.voted_at >= :from AND v.voted_at < :to"
            + " UNION SELECT q.id AS poll_id, s.voter_user_id AS person"
            + " FROM manacommunity.poll_secret_voter_roll s JOIN manacommunity.poll q ON q.id = s.poll_id"
            + " WHERE q.community_id = :communityId AND s.voted_at >= :from AND s.voted_at < :to";
    private static final String SURVEYS = " FROM manacommunity.survey s WHERE s.community_id = :communityId" + during("s");
    private static final String ANSWERS = " FROM manacommunity.survey_participation a JOIN manacommunity.survey s ON s.id = a.survey_id"
            + " WHERE s.community_id = :communityId AND a.answered_on >= :from AND a.answered_on < :to ";

    private static final String CIRCLES = " FROM manacommunity.social_circle c WHERE c.community_id = :communityId"
            + " AND c.status = 'ACTIVE' AND c.deleted_at IS NULL ";
    private static final String CIRCLE_MEMBERS = " FROM manacommunity.social_circle_member m"
            + " JOIN manacommunity.social_circle c ON c.id = m.circle_id WHERE c.community_id = :communityId"
            + " AND c.status = 'ACTIVE' AND c.deleted_at IS NULL AND m.status = 'ACTIVE' ";
    private static final String PARTIES = " FROM manacommunity.kitty_event e JOIN manacommunity.kitty_circle k ON k.id = e.circle_id"
            + " WHERE k.community_id = :communityId AND e.status NOT IN ('DRAFT', 'CANCELLED')"
            + " AND e.start_time >= :from AND e.start_time < :to ";
    private static final String CHAT = " FROM manacommunity.chat_message m"
            + " JOIN manacommunity.chat_conversation c ON c.id = m.conversation_id"
            + " WHERE c.community_id = :communityId AND m.is_deleted = FALSE AND m.timestamp >= :from AND m.timestamp < :to ";

    /** Everyone who posted, replied, reacted, voted or answered in the period, once each. */
    private static final String TOOK_PART = "SELECT COUNT(*) FROM (SELECT p.user_id AS person" + POSTS
            + "UNION SELECT c.user_id" + COMMENTS + "UNION SELECT r.user_id" + REACTIONS + "UNION SELECT l.user_id" + LIKES
            + "UNION SELECT f.author_id" + THREADS + "UNION SELECT c.author_id" + REPLIES + "UNION SELECT b.person FROM (" + BALLOTS
            + ") b UNION SELECT a.user_id" + ANSWERS + ") t";

    private static final String FEED_LINK = "/feed";
    private static final String NOTICES_LINK = "/notices";
    private static final String POLLS_LINK = "/polls";
    private static final String SURVEYS_LINK = "/surveys";
    private static final String FORUM_LINK = "/forum";
    private static final String CIRCLES_LINK = "/social-hub";
    private static final String KITTY_LINK = "/kitty-party";

    private final AnalyticsSql sql;

    private static String during(String table) {
        return " AND " + table + IN_PERIOD.formatted(table);
    }

    @Override
    public AnalyticsModule module() {
        return MODULE;
    }

    @Override
    public void build(String page, AnalyticsQuery query, AnalyticsReport.Builder report) {
        switch (page) {
            case "overview" -> overview(query, report);
            case "feed" -> feed(query, report);
            case "notices" -> notices(query, report);
            case "polls" -> polls(query, report);
            case "forum" -> forum(query, report);
            case "circles" -> circles(query, report);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void overview(AnalyticsQuery query, AnalyticsReport.Builder report) {
        AnalyticsSql.Change tookPart = sql.change(query, TOOK_PART);
        java.math.BigDecimal accounts = sql.number(query, "SELECT COUNT(*) FROM manacommunity.app_user u"
                + " WHERE u.community_id = :communityId AND u.is_active = TRUE");
        report.kpi("people", "People who took part", Unit.COUNT, tookPart, Better.UP, null)
                .kpi("share", "Compared with active accounts", Unit.PERCENT,
                        AnalyticsSql.percent(tookPart.current(), accounts), null)
                .kpi("posts", "Feed posts", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + POSTS), Better.UP, FEED_LINK)
                .kpi("threads", "Forum discussions", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + THREADS), Better.UP, FORUM_LINK)
                .kpi("notices", "Notices published", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + NOTICES), Better.NEITHER, NOTICES_LINK)
                .kpi("chat", "Chat messages", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + CHAT), Better.NEITHER, null)
                .attention("feed-reports", "Feed reports waiting for a moderator", sql.number(query, FEED_REPORTS),
                        Severity.WARNING, FEED_LINK)
                .attention("forum-reports", "Forum reports waiting for a moderator", sql.number(query, FORUM_REPORTS_OPEN),
                        Severity.WARNING, FORUM_LINK)
                .attention("no-reply", "Questions and complaints posted in the period with no comment",
                        sql.number(query, "SELECT COUNT(*)" + NO_REPLY), Severity.INFO, FEED_LINK)
                .chart("trend", "Feed and forum", ChartType.LINE, Unit.COUNT, List.of("Feed posts", "Forum discussions"),
                        sql.trend(query, daily("p.created_at", POSTS), daily("f.created_at", THREADS)))
                .note("Taking part means posting, commenting, reacting, voting in a poll or answering a survey.");
    }

    private void feed(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("posts", "Posts", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + POSTS), Better.UP, FEED_LINK)
                .kpi("authors", "People who posted", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT p.user_id)" + POSTS), Better.UP, FEED_LINK)
                .kpi("comments", "Comments", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + COMMENTS), Better.UP, FEED_LINK)
                .kpi("reactions", "Likes and reactions", Unit.COUNT, sql.change(query, "SELECT (SELECT COUNT(*)" + REACTIONS
                        + ") + (SELECT COUNT(*)" + LIKES + ")"), Better.UP, FEED_LINK)
                .chart("trend", "Posts and comments", ChartType.LINE, Unit.COUNT, List.of("Posts", "Comments"),
                        sql.trend(query, daily("p.created_at", POSTS), daily("c.created_at", COMMENTS)))
                .chart("types", "Posts by type", ChartType.BAR, Unit.COUNT, "Posts",
                        sql.points(query, "SELECT p.post_type, COUNT(*)" + POSTS + "GROUP BY p.post_type ORDER BY 2 DESC LIMIT 12"))
                .table("by-type", "Response by type of post",
                        List.of(Column.text("type", "Type"), new Column("posts", "Posts", Unit.COUNT),
                                new Column("comments", "Comments", Unit.COUNT), new Column("silent", "Without a comment", Unit.COUNT)),
                        sql.rows(query, "SELECT p.post_type AS type, COUNT(*) AS posts, SUM(p.comments_count) AS comments,"
                                + " SUM(CASE WHEN p.comments_count = 0 THEN 1 ELSE 0 END) AS silent"
                                + POSTS + "GROUP BY p.post_type ORDER BY posts DESC LIMIT 100"));
    }

    private void notices(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String receipts = "(SELECT COUNT(*) FROM manacommunity.notice_read_receipt r WHERE r.notice_id = n.id";
        report.kpi("published", "Notices published", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + NOTICES), Better.NEITHER, NOTICES_LINK)
                .kpi("opened", "Times opened", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + OPENED), Better.UP, NOTICES_LINK)
                .kpi("readers", "People who opened one", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT r.user_id)" + OPENED), Better.UP, NOTICES_LINK)
                .kpi("acknowledged", "Acknowledgements", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + ACKNOWLEDGED), Better.UP, NOTICES_LINK)
                .kpi("scheduled", "Scheduled", Unit.COUNT, sql.number(query, "SELECT COUNT(*) FROM manacommunity.notice n"
                        + " WHERE n.community_id = :communityId AND n.status = 'SCHEDULED'"), NOTICES_LINK)
                .chart("categories", "Notices by category", ChartType.BAR, Unit.COUNT, "Notices",
                        sql.points(query, "SELECT n.category, COUNT(*)" + NOTICES + "GROUP BY n.category ORDER BY 2 DESC"))
                .chart("trend", "Notices opened", ChartType.LINE, Unit.COUNT, "Opened", sql.trend(query, daily("r.read_at", OPENED)))
                .table("reach", "Reach of each notice",
                        List.of(Column.text("notice", "Notice"), Column.text("category", "Category"),
                                new Column("opened", "Opened by", Unit.COUNT), Column.text("needed", "Acknowledgement"),
                                new Column("acknowledged", "Acknowledged by", Unit.COUNT)),
                        sql.rows(query, "SELECT n.title AS notice, n.category AS category, " + receipts + ") AS opened,"
                                + " CASE WHEN n.requires_acknowledgement = TRUE THEN 'Needed' ELSE 'Not needed' END AS needed, "
                                + receipts + " AND r.is_acknowledged = TRUE) AS acknowledged" + NOTICES + "ORDER BY n.id DESC LIMIT 100"))
                .note("Reading a notice in the list without opening it is not recorded.");
    }

    private void polls(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("polls", "Polls added", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + POLLS_ADDED), Better.NEITHER, POLLS_LINK)
                .kpi("open", "Polls open now", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + POLLS
                        + "AND (q.closes_on IS NULL OR q.closes_on >= CURRENT_DATE)"), POLLS_LINK)
                .kpi("ballots", "Poll answers", Unit.COUNT, sql.change(query, "SELECT COUNT(*) FROM (" + BALLOTS + ") b"), Better.UP, POLLS_LINK)
                .kpi("voters", "People who voted", Unit.COUNT,
                        sql.change(query, "SELECT COUNT(DISTINCT b.person) FROM (" + BALLOTS + ") b"), Better.UP, POLLS_LINK)
                .kpi("surveys", "Surveys added", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + SURVEYS), Better.NEITHER, SURVEYS_LINK)
                .kpi("answers", "Survey answers", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + ANSWERS), Better.UP, SURVEYS_LINK)
                .table("poll-turnout", "Polls answered in the period",
                        List.of(Column.text("poll", "Poll"), Column.text("closes_on", "Closes"),
                                new Column("people", "People who voted", Unit.COUNT)),
                        sql.rows(query, "SELECT q.question AS poll, q.closes_on AS closes_on, COUNT(*) AS people FROM (" + BALLOTS
                                + ") b JOIN manacommunity.poll q ON q.id = b.poll_id"
                                + " GROUP BY q.id, q.question, q.closes_on ORDER BY people DESC LIMIT 100"))
                .table("survey-turnout", "Surveys answered in the period",
                        List.of(Column.text("survey", "Survey"), new Column("people", "People who answered", Unit.COUNT)),
                        sql.rows(query, "SELECT s.title AS survey, COUNT(*) AS people" + ANSWERS
                                + "GROUP BY s.id, s.title ORDER BY people DESC LIMIT 100"))
                .note("Shows how many people answered, never who chose what.");
    }

    private void forum(AnalyticsQuery query, AnalyticsReport.Builder report) {
        report.kpi("threads", "Discussions started", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + THREADS), Better.UP, FORUM_LINK)
                .kpi("replies", "Replies", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + REPLIES), Better.UP, FORUM_LINK)
                .kpi("people", "People who wrote", Unit.COUNT, sql.change(query, "SELECT COUNT(*) FROM (SELECT f.author_id AS person"
                        + THREADS + "UNION SELECT c.author_id" + REPLIES + ") t"), Better.UP, FORUM_LINK)
                .kpi("reports", "Posts reported", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + FORUM_REPORTS
                        + "AND r.created_at >= :from AND r.created_at < :to"), Better.DOWN, FORUM_LINK)
                .attention("reports", "Reports waiting for a moderator", sql.number(query, FORUM_REPORTS_OPEN), Severity.WARNING, FORUM_LINK)
                .chart("trend", "Discussions and replies", ChartType.LINE, Unit.COUNT, List.of("Discussions", "Replies"),
                        sql.trend(query, daily("f.created_at", THREADS), daily("c.created_at", REPLIES)))
                .chart("reasons", "Why posts were reported", ChartType.BAR, Unit.COUNT, "Reports",
                        sql.points(query, "SELECT r.reason, COUNT(*)" + FORUM_REPORTS
                                + "AND r.created_at >= :from AND r.created_at < :to GROUP BY r.reason ORDER BY 2 DESC LIMIT 12"))
                .table("categories", "By category",
                        List.of(Column.text("category", "Category"), new Column("threads", "Discussions", Unit.COUNT),
                                new Column("replies", "Replies", Unit.COUNT), new Column("silent", "Without a reply", Unit.COUNT)),
                        sql.rows(query, "SELECT COALESCE(f.category, 'Not set') AS category, COUNT(*) AS threads,"
                                + " SUM(f.comment_count) AS replies, SUM(CASE WHEN f.comment_count = 0 THEN 1 ELSE 0 END) AS silent"
                                + THREADS + "GROUP BY COALESCE(f.category, 'Not set') ORDER BY threads DESC LIMIT 100"));
    }

    private void circles(AnalyticsQuery query, AnalyticsReport.Builder report) {
        String attendance = " FROM manacommunity.kitty_event_attendance a JOIN manacommunity.kitty_event e ON e.id = a.event_id"
                + " JOIN manacommunity.kitty_circle k ON k.id = e.circle_id WHERE k.community_id = :communityId"
                + " AND a.attendance_status IN ('PRESENT', 'LATE') AND e.start_time >= :from AND e.start_time < :to ";
        report.kpi("circles", "Active circles", Unit.COUNT, sql.number(query, "SELECT COUNT(*)" + CIRCLES), CIRCLES_LINK)
                .kpi("members", "People in a circle", Unit.COUNT,
                        sql.number(query, "SELECT COUNT(DISTINCT m.user_id)" + CIRCLE_MEMBERS), CIRCLES_LINK)
                .kpi("kitty", "Active kitty groups", Unit.COUNT, sql.number(query, "SELECT COUNT(*) FROM manacommunity.kitty_circle k"
                        + " WHERE k.community_id = :communityId AND k.status = 'ACTIVE' AND k.deleted_at IS NULL"), KITTY_LINK)
                .kpi("parties", "Kitty get-togethers", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + PARTIES), Better.UP, KITTY_LINK)
                .kpi("attendance", "Attendance marked", Unit.COUNT, sql.change(query, "SELECT COUNT(*)" + attendance), Better.UP, KITTY_LINK)
                .attention("requests", "Requests to join a circle waiting over 7 days",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.social_circle_join_request j"
                                + " JOIN manacommunity.social_circle c ON c.id = j.circle_id WHERE c.community_id = :communityId"
                                + " AND c.status = 'ACTIVE' AND j.status = 'PENDING'"
                                + " AND j.created_at < LOCALTIMESTAMP - INTERVAL '7' DAY"), Severity.INFO, CIRCLES_LINK)
                .attention("disputes", "Open kitty disputes",
                        sql.number(query, "SELECT COUNT(*) FROM manacommunity.kitty_dispute d"
                                + " JOIN manacommunity.kitty_circle k ON k.id = d.circle_id"
                                + " WHERE k.community_id = :communityId AND d.status IN ('OPEN', 'UNDER_REVIEW')"),
                        Severity.WARNING, KITTY_LINK)
                .chart("categories", "Active circles by category", ChartType.BAR, Unit.COUNT, "Circles",
                        sql.points(query, "SELECT c.category_code, COUNT(*)" + CIRCLES + "GROUP BY c.category_code ORDER BY 2 DESC LIMIT 12"))
                .chart("venues", "Where kitty groups met", ChartType.DONUT, Unit.COUNT, "Get-togethers",
                        sql.points(query, "SELECT e.venue_type, COUNT(*)" + PARTIES + "GROUP BY e.venue_type ORDER BY 2 DESC"))
                .table("membership", "Membership by category",
                        List.of(Column.text("category", "Category"), new Column("members", "Memberships", Unit.COUNT),
                                new Column("outside", "From outside the society", Unit.COUNT)),
                        sql.rows(query, "SELECT c.category_code AS category, COUNT(*) AS members,"
                                + " SUM(CASE WHEN m.is_external = TRUE THEN 1 ELSE 0 END) AS outside"
                                + CIRCLE_MEMBERS + "GROUP BY c.category_code ORDER BY members DESC LIMIT 100"))
                .note("A circle with kitty features switched on also counts as a kitty group.")
                .note("Contributions and payouts are private to each kitty group and are not shown.");
    }

    private static String daily(String column, String source) {
        return "SELECT CAST(" + column + " AS DATE), COUNT(*)" + source + "GROUP BY CAST(" + column + " AS DATE)";
    }
}
