package com.manacommunity.api.experiences.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "experience_reviews")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExperienceReviewEntity {

    @Id
    @Column(name = "review_id", length = 64)
    private String reviewId;

    @Column(name = "experience_id", nullable = false, length = 64)
    private String experienceId;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "reviewer_name", length = 120)
    private String reviewerName;

    @Column(name = "reviewer_initials", length = 10)
    private String reviewerInitials;

    @Column(nullable = false)
    private Double rating;

    @Column(length = 200)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String body;

    @Column(name = "attended_date", length = 40)
    private String attendedDate;

    @Column(name = "created_at", length = 40)
    private String createdAt;

    @Column(name = "helpful_count", nullable = false)
    @Builder.Default
    private Integer helpfulCount = 0;

    @Column(name = "verified_attendee", nullable = false)
    @Builder.Default
    private Boolean verifiedAttendee = true;

    @Column(name = "photos_count", nullable = false)
    @Builder.Default
    private Integer photosCount = 0;
}
