package com.manacommunity.api.sports.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "sports_fan_stats",
    schema = "manacommunity",
    uniqueConstraints = @UniqueConstraint(name = "uq_sports_fan_stats_comm_user", columnNames = {"community_id", "user_id"})
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SportsFanStats {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "total_picks", nullable = false)
    @Builder.Default
    private int totalPicks = 0;

    @Column(name = "correct_picks", nullable = false)
    @Builder.Default
    private int correctPicks = 0;

    @Column(name = "power_picks_used", nullable = false)
    @Builder.Default
    private int powerPicksUsed = 0;

    @Column(name = "power_picks_won", nullable = false)
    @Builder.Default
    private int powerPicksWon = 0;

    @Column(name = "total_points", nullable = false)
    @Builder.Default
    private int totalPoints = 0;

    @Column(name = "current_streak", nullable = false)
    @Builder.Default
    private int currentStreak = 0;

    @Column(name = "best_streak", nullable = false)
    @Builder.Default
    private int bestStreak = 0;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        this.updatedAt = LocalDateTime.now();
    }
}
