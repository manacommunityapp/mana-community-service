package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class SocialAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime EARLIER = LocalDateTime.now().minusHours(2);

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new SocialAnalyticsProvider(sql);
    }

    @BeforeEach
    void records() {
        ignoreForeignKeys();
        post(9501L, COMMUNITY, 1, "QUESTION", false);
        post(9502L, COMMUNITY, 2, "GENERAL", false);
        post(9503L, COMMUNITY, 3, "GENERAL", true);
        post(9504L, OTHER_COMMUNITY, 4, "GENERAL", false);
        comment(9502L, 1);
        comment(9504L, 5);
        poll(9601L, COMMUNITY);
        poll(9602L, OTHER_COMMUNITY);
        vote(9601L, 1, 1);
        vote(9601L, 2, 1);
        vote(9601L, 1, 6);
        vote(9602L, 1, 7);
        jdbc.update("INSERT INTO manacommunity.poll_secret_voter_roll (poll_id, voter_user_id, voted_at) VALUES (9601, 8, ?)", EARLIER);
        notice(9701L, COMMUNITY);
        notice(9702L, OTHER_COMMUNITY);
        opened(9701L, 1, true);
        opened(9701L, 2, false);
        opened(9702L, 3, true);
    }

    @Test
    void participationCountsEachPersonOnce() {
        var report = report("overview");
        assertThat(kpi(report, "people").value()).isEqualByComparingTo("4");
        assertThat(kpi(report, "posts").value()).isEqualByComparingTo("2");
        assertThat(report.attention()).extracting(a -> a.key() + a.count()).containsExactly("no-reply1");
        assertThat(kpi(report("feed"), "comments").value()).isEqualByComparingTo("1");
    }

    @Test
    void pollsCountPeopleNotOptions() {
        var report = report("polls");
        assertThat(kpi(report, "polls").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "ballots").value()).isEqualByComparingTo("3");
        assertThat(report.tables().get(0).rows()).hasSize(1);
    }

    @Test
    void noticesCountOnlyThisSocietysReaders() {
        var report = report("notices");
        assertThat(kpi(report, "published").value()).isEqualByComparingTo("1");
        assertThat(kpi(report, "opened").value()).isEqualByComparingTo("2");
        assertThat(kpi(report, "acknowledged").value()).isEqualByComparingTo("1");
    }

    private void post(long id, long community, long user, String type, boolean deleted) {
        jdbc.update("INSERT INTO manacommunity.post (id, user_id, community_id, content, is_official, is_pinned, post_type,"
                + " visibility, priority, poll_anonymous, likes_count, comments_count, shares_count, bookmarks_count, views_count,"
                + " is_deleted, created_at, updated_at) VALUES (?, ?, ?, 'Text', FALSE, FALSE, ?, 'COMMUNITY', 'NORMAL', FALSE,"
                + " 0, 0, 0, 0, 0, ?, ?, ?)", id, user, community, type, deleted, EARLIER, EARLIER);
    }

    private void comment(long post, long user) {
        jdbc.update("INSERT INTO manacommunity.post_comment (post_id, user_id, content, likes_count, replies_count, is_pinned,"
                + " is_accepted_answer, is_deleted, created_at, updated_at) VALUES (?, ?, 'Text', 0, 0, FALSE, FALSE, FALSE, ?, ?)",
                post, user, EARLIER, EARLIER);
    }

    private void poll(long id, long community) {
        jdbc.update("INSERT INTO manacommunity.poll (id, question, allow_multiple, is_anonymous, voting_mode,"
                + " exclude_defaulters_over_days, owners_only, created_by, community_id, created_at)"
                + " VALUES (?, 'Question', TRUE, FALSE, 'ONE_FLAT_ONE_VOTE', 90, FALSE, 1, ?, ?)", id, community, EARLIER);
    }

    private void vote(long poll, long option, long user) {
        jdbc.update("INSERT INTO manacommunity.poll_option_vote (poll_id, option_id, voter_id, weight_applied, voted_at)"
                + " VALUES (?, ?, ?, 1, ?)", poll, option, user, EARLIER);
    }

    private void notice(long id, long community) {
        jdbc.update("INSERT INTO manacommunity.notice (id, title, body, category, priority, target_audience, pinned,"
                + " requires_acknowledgement, status, author_id, community_id, created_at, updated_at)"
                + " VALUES (?, 'Title', 'Text', 'GENERAL', 'NORMAL', 'ALL', FALSE, TRUE, 'PUBLISHED', 1, ?, ?, ?)",
                id, community, EARLIER, EARLIER);
    }

    private void opened(long notice, long user, boolean acknowledged) {
        jdbc.update("INSERT INTO manacommunity.notice_read_receipt (notice_id, user_id, read_at, acknowledged_at, is_acknowledged)"
                + " VALUES (?, ?, ?, ?, ?)", notice, user, EARLIER, acknowledged ? EARLIER : null, acknowledged);
    }
}
