package com.manacommunity.api.sports.scheduler;
import com.manacommunity.api.sports.repository.*;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.dto.*;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.model.SportsMeta;
import com.manacommunity.api.sports.model.TournamentType;
import com.manacommunity.api.sports.model.SportsVenue;


import com.manacommunity.api.model.Community;

import com.manacommunity.api.user.model.AppUser;

import com.manacommunity.api.model.*;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Entity @Table(name = "sports_tournament_config")
@Data @Builder(toBuilder = true) @NoArgsConstructor @AllArgsConstructor
public class SportsTournamentConfig {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String tournamentName;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sport_id")
    private SportsMeta sport;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "event_id")
    private SportsEvent event;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TournamentType tournamentType;

    // ── Team setup ────────────────────────────────────────────────
    @Column(nullable = false)
    private Integer totalTeams;

    // ── Group Stage config ────────────────────────────────────────
    private Integer numberOfGroups;        // e.g. 2 (Group A, Group B)
    private Integer teamsPerGroup;         // auto-calculated
    private Integer teamsAdvancingPerGroup;// top N from each group go to knockout

    // ── Knockout config ───────────────────────────────────────────
    private Boolean thirdPlaceMatch;       // play 3rd place match?
    private Boolean hasSeeding;            // seed teams 1..N before draw
    private String seedingOrder;           // RANDOM | TRADITIONAL | SEQUENTIAL | RANKING
    private Boolean byesFirstRoundOnly;    // Give all BYEs in 1st knockout round only
    private Boolean showByesInBracket;     // Show BYE match slots in bracket draw (16/32/64/128)
    private Boolean limitMatchesPerDay;    // Enforce maximum matches per participant per day
    private Integer maxMatchesPerDay;      // Maximum matches per participant per day limit
    private Boolean usePlayoffDays;        // Use separate custom days for playoffs / knockout rounds
    private String playoffDays;            // Comma-separated day-of-week indexes (e.g. "0,6")
    private String venueAssignType;        // Random | Snake | Sequential | Parallel
    @Column(columnDefinition = "TEXT")
    private String playoffRoundTimingsJson; // JSON string of per-round dates, times, durations, and modes

    // ── Swiss config ──────────────────────────────────────────────
    private Integer swissRounds;           // usually ceil(log2(teams))

    // ── Schedule timings ──────────────────────────────────────────
    @Column(nullable = false)
    private LocalDate startDate;

    private LocalDate endDate;

    private Integer matchDurationMinutes;
    private Integer breakBetweenMatchesMinutes;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "venue_id")
    private SportsVenue venue;

    // ── Points system (for round robin / group stage) ─────────────
    private Integer pointsForWin;          // default 2
    private Integer pointsForDraw;         // default 1
    private Integer pointsForLoss;         // default 0

    // ── Status ────────────────────────────────────────────────────
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TournamentStatus status;       // DRAFT | ACTIVE | LIVE | COMPLETED

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private AppUser createdBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by_user_id")
    private AppUser updatedBy;

    @OneToMany(mappedBy = "config", cascade = CascadeType.ALL)
    private List<SportsTournamentGroup> groups;

    @OneToMany(mappedBy = "config", cascade = CascadeType.ALL)
    private List<SportsTournamentMatch> matches;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @PrePersist  void onCreate() { alignCommunityWithEvent(); createdAt = updatedAt = LocalDateTime.now(); }
    @PreUpdate   void onUpdate() { alignCommunityWithEvent(); updatedAt = LocalDateTime.now(); }

    private void alignCommunityWithEvent() {
        if (event != null && event.getCommunity() != null) {
            if (community == null) {
                community = event.getCommunity();
            } else if (community.getId() != null && event.getCommunity().getId() != null
                    && !Objects.equals(community.getId(), event.getCommunity().getId())) {
                throw new IllegalStateException("Sports tournament config and event must belong to the same community");
            }
        }
        if (community == null) {
            throw new IllegalStateException("A sports tournament config must belong to a community");
        }
    }

    public enum TournamentStatus { DRAFT, ACTIVE, LIVE, COMPLETED, CANCELLED }
}
