package com.manacommunity.api.sports.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "sports_fan_pick",
    schema = "manacommunity",
    uniqueConstraints = @UniqueConstraint(name = "uq_sports_fan_pick_match_user", columnNames = {"match_id", "user_id"})
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SportsFanPick {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "match_id", nullable = false)
    private Long matchId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "picked_side", nullable = false, length = 16)
    private String pickedSide; // "TEAM_A" or "TEAM_B"

    @Column(name = "picked_team_id")
    private Long pickedTeamId;

    @Column(name = "picked_team_name", length = 200)
    private String pickedTeamName;

    @Column(name = "is_power_pick", nullable = false)
    @Builder.Default
    private boolean powerPick = false;

    @Column(name = "player_pick", length = 200)
    private String playerPick;

    @Column(name = "score_call", length = 80)
    private String scoreCall;

    @Column(name = "poll_answer", length = 200)
    private String pollAnswer;

    @Column(name = "status", nullable = false, length = 16)
    @Builder.Default
    private String status = "PENDING"; // PENDING | WON | LOST | VOID

    @Column(name = "points_awarded", nullable = false)
    @Builder.Default
    private int pointsAwarded = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
