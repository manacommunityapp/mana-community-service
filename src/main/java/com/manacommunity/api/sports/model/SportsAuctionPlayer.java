package com.manacommunity.api.sports.model;
import com.manacommunity.api.model.Community;


import com.manacommunity.api.user.model.AppUser;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity 
@Table(name = "sports_auction_player")
@Data 
@Builder 
@NoArgsConstructor 
@AllArgsConstructor
public class SportsAuctionPlayer {

    @Id 
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "config_id")
    private SportsAuctionConfig config;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    private Community community;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private AppUser user;

    @Column(name = "player_name", nullable = false, length = 150)
    private String playerName;

    @Column(nullable = false, length = 50)
    private String category;

    @Column(name = "player_role", length = 50)
    private String playerRole;
    private Integer age;

    @Column(nullable = false)
    private Integer basePrice;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String statsJson;  // {"matches":42,"runs":1200,"wickets":38}

    @Column(nullable = false)
    private Integer queueOrder;

    /** Player's numeric rating copied from SportsPlayerRanking at auction player creation time. */
    @Column
    private Integer rating;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlayerStatus status;

    @Version
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_team_id")
    private SportsAuctionTeam assignedTeam;

    private Long soldPrice;
    private Boolean rtmUsed;
    private LocalDateTime soldAt;
    private LocalDateTime uploadedAt;

    private Integer innings;

    @Column(name = "best_bowling", length = 20)
    private String bestBowling;

    @Column(name = "cricheroes_id", length = 100)
    private String cricheroesId;

    @Column(name = "cricheroes_url", length = 500)
    private String cricheroesUrl;

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    public enum PlayerStatus { QUEUED, SELLING, SOLD, PASSED, RETAINED, WITHDRAWN }
}
