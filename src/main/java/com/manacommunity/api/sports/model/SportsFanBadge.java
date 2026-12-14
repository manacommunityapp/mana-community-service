package com.manacommunity.api.sports.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "sports_fan_badge",
    schema = "manacommunity",
    uniqueConstraints = @UniqueConstraint(name = "uq_sports_fan_badge_user_code", columnNames = {"community_id", "user_id", "badge_code"})
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SportsFanBadge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "badge_code", nullable = false, length = 64)
    private String badgeCode;

    @Column(name = "badge_name", nullable = false, length = 120)
    private String badgeName;

    @Column(name = "badge_description", length = 300)
    private String badgeDescription;

    @Column(name = "badge_icon", length = 32)
    private String badgeIcon;

    @Column(name = "rarity", nullable = false, length = 20)
    @Builder.Default
    private String rarity = "common";

    @Column(name = "earned_at", nullable = false)
    private LocalDateTime earnedAt;

    @PrePersist
    protected void onCreate() {
        if (this.earnedAt == null) {
            this.earnedAt = LocalDateTime.now();
        }
    }
}
