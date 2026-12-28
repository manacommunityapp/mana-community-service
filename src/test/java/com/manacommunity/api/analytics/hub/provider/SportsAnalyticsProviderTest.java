package com.manacommunity.api.analytics.hub.provider;

import com.manacommunity.api.analytics.hub.AnalyticsProvider;
import com.manacommunity.api.analytics.hub.AnalyticsProviderTestBase;
import com.manacommunity.api.analytics.hub.AnalyticsReport;
import com.manacommunity.api.analytics.hub.AnalyticsSql;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SportsAnalyticsProviderTest extends AnalyticsProviderTestBase {

    private static final LocalDateTime NOW = LocalDateTime.now();
    private long nextId = 1;

    @Override
    protected AnalyticsProvider provider(AnalyticsSql sql) {
        return new SportsAnalyticsProvider(sql);
    }

    @BeforeEach
    void setUp() {
        ignoreForeignKeys();
    }

    @Test
    void overviewAndRegistrationsIsolateSociety() {
        long ev1 = sportsEvent(COMMUNITY, "Cricket Premier", "LIVE");
        long ev2 = sportsEvent(OTHER_COMMUNITY, "Other Event", "LIVE");

        registration(COMMUNITY, ev1, "CONFIRMED", "TEAM", "MANA_NATIVE", false, false);
        registration(COMMUNITY, ev1, "PENDING", "SINGLES", "GOOGLE_FORMS", true, true);
        registration(COMMUNITY, ev1, "WITHDRAWN", "DOUBLES", "MANA_NATIVE", false, false);
        registration(OTHER_COMMUNITY, ev2, "CONFIRMED", "TEAM", "MANA_NATIVE", false, false);

        match(COMMUNITY, "QUARTER_FINAL", "COMPLETED", "Tigers", 90);
        match(OTHER_COMMUNITY, "FINAL", "COMPLETED", "OtherTeam", 120);

        long session1 = openPlaySession(COMMUNITY, "Badminton", "OPEN");
        openPlayParticipant(session1, USER);
        long session2 = openPlaySession(OTHER_COMMUNITY, "Tennis", "OPEN");
        openPlayParticipant(session2, USER + 1);

        AnalyticsReport overview = report("overview");
        assertThat(kpi(overview, "events").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "registrations").value()).isEqualByComparingTo("2");
        assertThat(kpi(overview, "matches").value()).isEqualByComparingTo("1");
        assertThat(kpi(overview, "open-play").value()).isEqualByComparingTo("1");

        AnalyticsReport regs = report("registrations");
        assertThat(kpi(regs, "total").value()).isEqualByComparingTo("3");
        assertThat(kpi(regs, "confirmed").value()).isEqualByComparingTo("1");
        assertThat(kpi(regs, "pending").value()).isEqualByComparingTo("1");
        assertThat(kpi(regs, "external").value()).isEqualByComparingTo("1");
    }

    @Test
    void tournamentsAndAuctionsComputeTotalsWithoutOtherSociety() {
        long ev1 = sportsEvent(COMMUNITY, "League", "LIVE");
        match(COMMUNITY, "SEMI_FINAL", "COMPLETED", "Falcons", 60);
        match(COMMUNITY, "SEMI_FINAL", "CANCELLED", null, null);
        match(OTHER_COMMUNITY, "FINAL", "COMPLETED", "Outsiders", 180);

        long cfg = auctionConfig(COMMUNITY, "Season 1", "LIVE");
        auctionTeam(COMMUNITY, cfg, "Falcons", 100000L, 45000L, 55000L);
        auctionPlayer(COMMUNITY, cfg, "Batsman", "SOLD", 45000L);
        auctionPlayer(OTHER_COMMUNITY, cfg + 10, "Batsman", "SOLD", 99000L);

        AnalyticsReport tournaments = report("tournaments");
        assertThat(kpi(tournaments, "scheduled").value()).isEqualByComparingTo("1");
        assertThat(kpi(tournaments, "completed").value()).isEqualByComparingTo("1");
        assertThat(kpi(tournaments, "cancelled").value()).isEqualByComparingTo("1");
        assertThat(kpi(tournaments, "avg-duration").value()).isEqualByComparingTo("60");

        AnalyticsReport auctions = report("auctions");
        assertThat(kpi(auctions, "auctions").value()).isEqualByComparingTo("1");
        assertThat(kpi(auctions, "sold-players").value()).isEqualByComparingTo("1");
        assertThat(kpi(auctions, "sold-value").value()).isEqualByComparingTo("45000");
    }

    private long sportsEvent(long communityId, String name, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.sports_event (id, uuid, name, min_age, max_age, active,"
                        + " admin_approval_required, mandatory_mixed_doubles, allow_higher_age_category,"
                        + " allow_multiple_categories, captain_nomination_open, community_id, status, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, UUID.randomUUID().toString(), name, 10, 60, true, true, false, false, false, false,
                communityId, status, NOW.minusDays(2));
        return id;
    }

    private void registration(long communityId, long eventId, String status, String matchType,
                              String source, boolean external, boolean looking) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.sports_event_registration (id, event_id, community_id, user_id,"
                        + " status, match_type, registration_source, is_external_guest, looking_for_partner, registered_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, eventId, communityId, USER + id, status, matchType, source, external, looking, NOW.minusHours(3));
    }

    private void match(long communityId, String round, String status, String winner, Integer duration) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.sports_tournament_match (id, version, config_id, community_id,"
                        + " round, scheduled_at, duration_minutes, status, winner_name, result_type,"
                        + " is_reserve_day_match, reminder_sent, scoring_paused, scorer_fencing_token, completed_at, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, 0L, 1L, communityId, round, NOW.minusHours(4), duration, status, winner,
                "COMPLETED".equals(status) ? "WIN" : null, false, false, false, 0L,
                "COMPLETED".equals(status) ? NOW.minusHours(2) : null, NOW.minusDays(1));
    }

    private long auctionConfig(long communityId, String season, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.sports_auction_config (id, sport_id, community_id, season_name,"
                        + " auction_format, total_teams, total_players, budget_per_team, base_price,"
                        + " bid_increment_default, bid_increment_threshold, bid_increment_above, bid_timer_seconds,"
                        + " rtm_enabled, unsold_rule, status, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, 1L, communityId, season, "OPEN_AUCTION", 4, 20, 100000L, 1000,
                500, 10000L, 1000, 30, true, "ROTATION_AUCTION", status, NOW.minusDays(3));
        return id;
    }

    private void auctionTeam(long communityId, long cfg, String name, long budget, long spent, long remaining) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.sports_auction_team (id, config_id, community_id, team_name,"
                        + " total_budget, remaining_budget, reserved_budget, spent, rtm_cards_remaining, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?)",
                id, cfg, communityId, name, budget, remaining, 0L, spent, 2, NOW.minusDays(2));
    }

    private void auctionPlayer(long communityId, long cfg, String category, String status, long soldPrice) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.sports_auction_player (id, config_id, community_id, player_name,"
                        + " category, base_price, queue_order, status, sold_price, sold_at, uploaded_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id, cfg, communityId, "Player " + id, category, 1000, (int) id, status, soldPrice,
                NOW.minusHours(5), NOW.minusDays(2));
    }

    private long openPlaySession(long communityId, String sport, String status) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.open_play_session (id, community_id, sport, court_id, session_date,"
                        + " start_time, end_time, max_players, allow_external_players, organizer_id, status, created_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                id, communityId, sport, 1L, TODAY.plusDays(1), "18:00:00", "19:00:00", 8, false, USER, status, Instant.now());
        return id;
    }

    private void openPlayParticipant(long sessionId, long userId) {
        long id = nextId++;
        jdbc.update("INSERT INTO manacommunity.open_play_participant (id, session_id, user_id, joined_at, confirmed, status, is_external)"
                        + " VALUES (?,?,?,?,?,?,?)",
                id, sessionId, userId, Instant.now(), false, "JOINED", false);
    }
}
