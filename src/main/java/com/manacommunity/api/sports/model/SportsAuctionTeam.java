package com.manacommunity.api.sports.model;
import com.manacommunity.api.model.Community;


import com.manacommunity.api.user.model.AppUser;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.util.List;

@Entity 
@Table(name = "sports_auction_team")
@Data 
@Builder 
@NoArgsConstructor 
@AllArgsConstructor
public class SportsAuctionTeam {

    @Id 
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "config_id")
    private SportsAuctionConfig config;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    private Community community;

    @Column(name = "team_name", nullable = false, length = 100)
    private String teamName;

    @Column(name = "owner_name", length = 100)
    private String ownerName;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_user_id")
    private AppUser ownerUser;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "captain_user_id")
    private AppUser captainUser;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "event_id")
    private SportsEvent event;

    @Column(name = "event_id", insertable = false, updatable = false)
    private Long eventId;

    public Long getEventId() {
        return eventId != null ? eventId : (event != null ? event.getId() : null);
    }

    @Column(name = "color_hex", length = 10)
    private String colorHex;

    @Column(name = "logo_url", columnDefinition = "TEXT")
    private String logoUrl;

    @Column(name = "logo_emoji", length = 16)
    private String logoEmoji;

    @Column(nullable = false)
    private Long totalBudget;

    @Column(nullable = false)
    private Long remainingBudget;

    @Builder.Default
    @Column(name = "reserved_budget", nullable = false)
    private Long reservedBudget = 0L;

    @Column(nullable = false)
    private Long spent;

    @Builder.Default
    @Column(name = "rtm_cards_remaining", nullable = false)
    private Integer rtmCardsRemaining = 2;

    public long getAvailableBudget() {
        long rem = remainingBudget != null ? remainingBudget : 0L;
        long res = reservedBudget != null ? reservedBudget : 0L;
        return Math.max(0L, rem - res);
    }

    @Version
    private Long version;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @OneToMany(mappedBy = "assignedTeam")
    private List<SportsAuctionPlayer> players;

    @Column(name = "captain_nomination")
    private Boolean captainNomination = false;

    @Column(name = "captain_confirmation")
    private Boolean captainConfirmation = false;

    private LocalDateTime createdAt;
    
    @PrePersist  void onCreate() { createdAt = LocalDateTime.now(); }
}
