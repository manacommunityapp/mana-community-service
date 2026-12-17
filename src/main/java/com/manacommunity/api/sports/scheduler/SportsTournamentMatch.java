package com.manacommunity.api.sports.scheduler;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.sports.model.MatchRound;
import com.manacommunity.api.sports.model.MatchStatus;
import com.manacommunity.api.sports.model.ResultType;


import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsCourt;
import com.manacommunity.api.sports.model.SportsVenue;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity @Table(name = "sports_tournament_match")
@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class SportsTournamentMatch {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "config_id", nullable = false,
                foreignKey = @ForeignKey(name = "fk_tournament_match_config"))
    @OnDelete(action = OnDeleteAction.CASCADE)   // delete matches when their config is deleted
    private SportsTournamentConfig config;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private com.manacommunity.api.model.Community community;

    // ── Bracket / group context ───────────────────────────────────
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id")
    private SportsTournamentGroup group;   // null for knockout rounds

    @Enumerated(EnumType.STRING)
    private MatchRound round;

    private Integer roundNumber;     // e.g. 1 for QF, 2 for SF, 3 for F
    private Integer matchNumber;     // match 1, 2, 3 in the round
    private Integer bracketSlot;     // position in bracket visualization

    // ── Teams ─────────────────────────────────────────────────────
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_a_id")
    private SportsAuctionTeam teamA;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_b_id")
    private SportsAuctionTeam teamB;

    @Column(name = "placeholder_team_a")
    private String placeholderTeamA;

    @Column(name = "placeholder_team_b")
    private String placeholderTeamB;

    // For bracket: which match does the winner come from?
    private Long winnerFeedFromMatchA;   // match id
    private Long winnerFeedFromMatchB;   // match id

    // Where does the winner/loser of THIS match go?
    private Long winnerAdvancesToMatchId;
    private Long loserSentToMatchId;     // for double elimination

    // ── Stage / Version ─────────────────────────────────────────────
    @Column(name = "stage_id")
    private Long stageId;

    @Column(name = "schedule_version_id")
    private Long scheduleVersionId;

    @Column(name = "is_reserve_day_match", nullable = false)
    private boolean reserveDayMatch;

    @Column(name = "postponed_from_match_id")
    private Long postponedFromMatchId;

    // ── Schedule ──────────────────────────────────────────────────
    @Column(nullable = false)
    private LocalDateTime scheduledAt;

    private Integer durationMinutes;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "venue_id")
    private SportsVenue venue;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "court_id")
    private SportsCourt court;

    // ── Result ────────────────────────────────────────────────────
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MatchStatus status;

    private String  scoreTeamA;    // flexible: "45 runs", "21-18,21-15"
    private String  scoreTeamB;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "winner_team_id")
    private SportsAuctionTeam winner;

    @Column(name = "winner_name")
    private String winnerName;

    @Column(name = "winner_side")
    private String winnerSide;

    @Enumerated(EnumType.STRING)
    private ResultType resultType;

    private String  winMargin;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "toss_winner_team_id")
    private SportsAuctionTeam tossWinner;

    private String  tossDecision;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "man_of_match_id")
    private SportsAuctionPlayer manOfMatch;

    @Column(columnDefinition = "TEXT")
    private String  matchSummary;

    private String  umpires;

    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private String  matchNotes;

    @Column(columnDefinition = "TEXT")
    private String  matchConfigOverrideJson;

    // ── Community feed visibility ─────────────────────────────────
    /** null = inherit from event → tournament; true/false = explicit override. */
    @Column(name = "show_in_feed")
    private Boolean showInFeed;

    /** null = inherit from policy; true/false = explicit override to post result to feed upon completion. */
    @Column(name = "post_to_feed")
    private Boolean postToFeed;

    /** Id of the feed result post once published (prevents duplicate posts). */
    @Column(name = "feed_result_post_id")
    private Long feedResultPostId;

    // ── Swiss round ───────────────────────────────────────────────
    private Integer swissRoundNumber;

    // ── Self-match reminder bookkeeping ───────────────────────────
    /** True once the "your match starts soon" reminder has been emailed (prevents duplicates). */
    @Column(name = "reminder_sent", nullable = false)
    @Builder.Default
    private boolean reminderSent = false;

    @Column(name = "reminder_sent_at")
    private LocalDateTime reminderSentAt;

    // ── Live scoring state ───────────────────────────────────────
    /** The innings the scorer has moved on to; null until an innings is explicitly started. */
    @Column(name = "live_innings")
    private Integer liveInnings;

    @Column(name = "scoring_paused", nullable = false)
    @Builder.Default
    private boolean scoringPaused = false;

    // ── Scorer lease & fencing protocol ──────────────────────────
    @Column(name = "scorer_user_id")
    private Long scorerUserId;

    @Column(name = "scorer_fencing_token", nullable = false)
    @Builder.Default
    private Long scorerFencingToken = 0L;

    @Column(name = "scorer_lease_expires_at")
    private LocalDateTime scorerLeaseExpiresAt;

    private LocalDateTime createdAt;

    @PrePersist void onCreate() {
        alignCommunityWithConfig();
        createdAt = LocalDateTime.now();
    }

    @PreUpdate void onUpdate() { alignCommunityWithConfig(); }

    private void alignCommunityWithConfig() {
        if (config == null || config.getCommunity() == null) {
            throw new IllegalStateException("A sports match must belong to a community-scoped tournament config");
        }
        if (community == null) {
            community = config.getCommunity();
            return;
        }
        if (community.getId() != null && config.getCommunity().getId() != null
                && !Objects.equals(community.getId(), config.getCommunity().getId())) {
            throw new IllegalStateException("Sports match and tournament config must belong to the same community");
        }
    }
}
