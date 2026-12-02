package com.manacommunity.api.education.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "education_sections", schema = "manacommunity",
        uniqueConstraints = @UniqueConstraint(name = "uq_education_section_year", columnNames = {"class_id", "academic_year_id", "name"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EducationSection {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "institution_id", nullable = false)
    private Long institutionId;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(name = "branch_id", nullable = false)
    private Long branchId;
    @Column(name = "class_id", nullable = false)
    private Long classId;
    @Column(name = "academic_year_id", nullable = false)
    private Long academicYearId;
    @Column(nullable = false, length = 40)
    private String name;
    @Column(nullable = false)
    @Builder.Default
    private int capacity = 0;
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
