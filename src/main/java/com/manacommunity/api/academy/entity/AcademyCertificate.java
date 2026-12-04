package com.manacommunity.api.academy.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "academy_certificate")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AcademyCertificate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "certificate_number", nullable = false, unique = true, length = 80)
    private String certificateNumber;

    @Column(name = "program_id", nullable = false)
    private Long programId;

    @Column(name = "enrollment_id", nullable = false, unique = true)
    private Long enrollmentId;

    @Column(name = "program_title", nullable = false, length = 300)
    private String programTitle;

    @Column(name = "category_name", length = 100)
    private String categoryName;

    @Column(name = "instructor_name", length = 150)
    private String instructorName;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "user_name", length = 150)
    private String userName;

    @Column(name = "recipient_flat", length = 60)
    private String recipientFlat;

    @Column(name = "grade_score", length = 40)
    private String gradeScore;

    @Column(name = "skills_acquired", columnDefinition = "TEXT")
    private String skillsAcquired;

    @Column(name = "verification_hash", nullable = false, unique = true, length = 128)
    private String verificationHash;

    @Column(nullable = false)
    @Builder.Default
    private boolean revoked = false;

    @Column(name = "issue_date", nullable = false)
    @Builder.Default
    private LocalDate issueDate = LocalDate.now();

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
