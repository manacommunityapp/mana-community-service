package com.manacommunity.api.sports.challenge;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "sports_open_challenge")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SportsOpenChallenge {

    public enum Status { OPEN, ACCEPTED, COMPLETED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(nullable = false, length = 30)
    private String sport;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(nullable = false, length = 60)
    private String format;

    @Column(length = 150)
    private String venue;

    @Column(name = "scheduled_time", length = 60)
    private String scheduledTime;

    @Column(length = 500)
    private String notes;

    @Column(name = "creator_user_id", nullable = false)
    private Long creatorUserId;

    @Column(name = "creator_name", length = 150)
    private String creatorName;

    @Column(name = "creator_flat", length = 40)
    private String creatorFlat;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private Status status = Status.OPEN;

    @Column(name = "challenger_user_id")
    private Long challengerUserId;

    @Column(name = "challenger_name", length = 150)
    private String challengerName;

    @Column(name = "challenger_flat", length = 40)
    private String challengerFlat;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
