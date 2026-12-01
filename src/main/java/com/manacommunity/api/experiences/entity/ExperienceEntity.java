package com.manacommunity.api.experiences.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "experiences")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExperienceEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "organizer_user_id")
    private Long organizerUserId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 40)
    private String category;

    @Column(length = 20)
    private String emoji;

    @Column(name = "backdrop_color", length = 20)
    private String backdropColor;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "organizer_name", length = 120)
    private String organizerName;

    @Column(name = "organizer_verified", nullable = false)
    @Builder.Default
    private Boolean organizerVerified = false;

    @Column(length = 200)
    private String venue;

    @Column(name = "venue_area", length = 120)
    private String venueArea;

    @Column(name = "start_date", length = 40)
    private String startDate;

    @Column(name = "start_time", length = 20)
    private String startTime;

    @Column(name = "duration_mins")
    private Integer durationMins;

    @Column(name = "is_free", nullable = false)
    @Builder.Default
    private Boolean isFree = false;

    @Column(name = "price_individual")
    private Integer priceIndividual;

    @Column(name = "price_group")
    private Integer priceGroup;

    @Column(name = "group_min_size")
    private Integer groupMinSize;

    @Column(name = "group_current_size")
    private Integer groupCurrentSize;

    @Column(name = "group_deadline", length = 40)
    private String groupDeadline;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String visibility = "OPEN";

    @Column(name = "community_tag", length = 80)
    private String communityTag;

    @Column(nullable = false)
    @Builder.Default
    private Integer capacity = 50;

    @Column(name = "registered_count", nullable = false)
    @Builder.Default
    private Integer registeredCount = 0;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "UPCOMING";

    @Column(name = "is_featured", nullable = false)
    @Builder.Default
    private Boolean isFeatured = false;

    @Column(name = "tags_csv", columnDefinition = "TEXT")
    private String tagsCsv;

    @Column(name = "age_suitability", length = 80)
    private String ageSuitability;

    @Column(name = "refund_policy", length = 160)
    private String refundPolicy;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
