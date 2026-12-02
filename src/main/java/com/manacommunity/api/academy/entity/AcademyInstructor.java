package com.manacommunity.api.academy.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "academy_instructor",
       uniqueConstraints = @UniqueConstraint(columnNames = {"community_id", "user_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AcademyInstructor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(length = 200)
    private String email;

    @Column(length = 40)
    private String phone;

    @Column(length = 150)
    private String profession;

    @Column(columnDefinition = "TEXT")
    private String bio;

    @Column(name = "profile_pic_url", length = 500)
    private String profilePicUrl;

    @Column(length = 60)
    private String tower;

    @Column(name = "flat_number", length = 40)
    private String flatNumber;

    @Column(columnDefinition = "TEXT")
    private String skills;

    @Column(name = "experience_years")
    @Builder.Default
    private int experienceYears = 0;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "APPLIED"; // APPLIED, COMMUNITY_VERIFIED, APPROVED, REJECTED, SUSPENDED

    @Column(name = "total_sessions")
    @Builder.Default
    private int totalSessions = 0;

    @Column(name = "total_learners")
    @Builder.Default
    private int totalLearners = 0;

    @Column(name = "average_rating", precision = 3, scale = 2)
    @Builder.Default
    private BigDecimal averageRating = new BigDecimal("5.00");

    @Column(name = "review_count")
    @Builder.Default
    private int reviewCount = 0;

    @Column(name = "approved_by")
    private Long approvedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
