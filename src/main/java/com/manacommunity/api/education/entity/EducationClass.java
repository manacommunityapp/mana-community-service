package com.manacommunity.api.education.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "education_classes", schema = "manacommunity",
        uniqueConstraints = @UniqueConstraint(name = "uq_education_class_code", columnNames = {"branch_id", "code"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EducationClass {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "institution_id", nullable = false)
    private Long institutionId;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(name = "branch_id", nullable = false)
    private Long branchId;
    @Column(name = "grade_level", nullable = false, length = 40)
    private String gradeLevel;
    @Column(nullable = false, length = 100)
    private String name;
    @Column(nullable = false, length = 40)
    private String code;
    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;
    @Column(name = "created_by", nullable = false)
    private Long createdBy;
    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private OffsetDateTime createdAt = OffsetDateTime.now();
    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private OffsetDateTime updatedAt = OffsetDateTime.now();
    @PreUpdate protected void onUpdate() { updatedAt = OffsetDateTime.now(); }
}
