package com.manacommunity.api.academy.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "academy_review",
       uniqueConstraints = @UniqueConstraint(columnNames = {"program_id", "user_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AcademyReview {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "program_id", nullable = false)
    private Long programId;

    @Column(name = "instructor_id")
    private Long instructorId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "user_name", length = 150)
    private String userName;

    @Column(name = "overall_rating", nullable = false)
    private int overallRating;

    @Column(name = "instructor_rating")
    private Integer instructorRating;

    @Column(name = "content_rating")
    private Integer contentRating;

    @Column(name = "review_comment", columnDefinition = "TEXT")
    private String reviewComment;

    @Column(name = "would_recommend", nullable = false)
    @Builder.Default
    private boolean wouldRecommend = true;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
