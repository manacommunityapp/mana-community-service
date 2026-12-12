package com.manacommunity.api.sports.model;
import com.manacommunity.api.model.Community;


import com.manacommunity.api.user.model.AppUser;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.List;

@Entity 
@Table(name = "sports_auction_config")
@Data 
@Builder 
@NoArgsConstructor 
@AllArgsConstructor
public class SportsAuctionConfig {

    @Id 
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sport_id", nullable = false)
    private SportsMeta sport;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    private com.manacommunity.api.model.Community community;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "event_id")
    private SportsEvent event;

    @Column(name = "season_name", nullable = false, length = 100)
    private String seasonName;

    @Enumerated(EnumType.STRING)
    @Column(name = "auction_format", nullable = false, length = 30)
    private AuctionFormat auctionFormat;

    @Column(nullable = false)
    private Integer totalTeams;

    @Column(nullable = false)
    private Integer totalPlayers;

    @Column(nullable = false)
    private Long budgetPerTeam;

    // ── Bidding Rules (all dynamically configurable) ──
    @Column(nullable = false)
    private Integer basePrice;

    @Column(nullable = false)
    private Integer bidIncrementDefault;       // e.g. ₹1,000

    @Column(nullable = false)
    private Long bidIncrementThreshold;        // e.g. ₹10,000

    @Column(nullable = false)
    private Integer bidIncrementAbove;         // e.g. ₹5,000 above threshold

    @Column(nullable = false)
    private Integer bidTimerSeconds;

    /** Players every team must have before any team may buy more; null or 0 means no limit. */
    @Column(name = "squad_limit")
    private Integer squadLimit;

    @Column(nullable = false)
    private Boolean rtmEnabled;

    @Enumerated(EnumType.STRING)
    @Column(name = "unsold_rule", nullable = false, length = 30)
    private UnsoldRule unsoldRule;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AuctionStatus status;

    @Version
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private AppUser createdBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by_user_id")
    private AppUser updatedBy;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @OneToMany(mappedBy = "config", cascade = CascadeType.ALL)
    private List<SportsAuctionTeam> teams;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @OneToMany(mappedBy = "config", cascade = CascadeType.ALL)
    @org.hibernate.annotations.BatchSize(size = 50)
    private List<SportsAuctionPlayer> players;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @OneToMany(mappedBy = "config", cascade = CascadeType.ALL)
    @org.hibernate.annotations.BatchSize(size = 50)
    private List<SportsAuctionDisputeCommittee> committeeMembers;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @PrePersist  void onCreate() { createdAt = updatedAt = LocalDateTime.now(); }
    @PreUpdate   void onUpdate() { updatedAt = LocalDateTime.now(); }

    /**
     * Core business rule: calculate the next bid increment based on current bid.
     * Rule: below threshold → bidIncrementDefault
     *       at or above threshold → bidIncrementAbove
     */
    public int calculateNextIncrement(long currentBid) {
        return currentBid >= bidIncrementThreshold
            ? bidIncrementAbove
            : bidIncrementDefault;
    }

    public long calculateNextBid(long currentBid) {
        return currentBid + calculateNextIncrement(currentBid);
    }

    public enum AuctionFormat  { OPEN_AUCTION, SILENT_AUCTION, DRAFT_FORMAT }

    public enum AuctionStatus {
        DRAFT, ACTIVE, LIVE, COMPLETED, CANCELLED;

        private static final java.util.Map<AuctionStatus, java.util.Set<AuctionStatus>> ALLOWED =
                java.util.Map.of(
                        DRAFT,     java.util.Set.of(ACTIVE, CANCELLED),
                        ACTIVE,    java.util.Set.of(LIVE, DRAFT, COMPLETED, CANCELLED),
                        LIVE,      java.util.Set.of(ACTIVE, COMPLETED, CANCELLED),
                        COMPLETED, java.util.Set.of(),
                        CANCELLED, java.util.Set.of()
                );

        public boolean canTransitionTo(AuctionStatus target) {
            return ALLOWED.getOrDefault(this, java.util.Set.of()).contains(target);
        }
    }

    public enum UnsoldRule     { ROTATION_AUCTION, RESERVE_POOL, RE_AUCTION_BASE }
}
