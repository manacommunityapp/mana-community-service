package com.manacommunity.api.sports.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "sports_matchmaking_profile",
    schema = "manacommunity",
    uniqueConstraints = @UniqueConstraint(name = "uq_sports_matchmaking_comm_user", columnNames = {"community_id", "user_id"})
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SportsMatchmakingProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "display_name", nullable = false, length = 200)
    private String displayName;

    @Column(name = "flat_no", length = 80)
    private String flatNo;

    @Column(name = "location", length = 200)
    private String location;

    @Column(name = "bio", columnDefinition = "TEXT")
    private String bio;

    @Column(name = "sports_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String sportsJson = "[]";

    @Column(name = "preferred_days_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String preferredDaysJson = "[]";

    @Column(name = "preferred_time", nullable = false, length = 32)
    @Builder.Default
    private String preferredTime = "FLEXIBLE";

    @Column(name = "looking_for_partner", nullable = false)
    @Builder.Default
    private boolean lookingForPartner = true;

    @Column(name = "playpal_ids_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String playpalIdsJson = "[]";

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        this.updatedAt = LocalDateTime.now();
    }
}
