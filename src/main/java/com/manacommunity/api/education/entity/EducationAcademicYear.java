package com.manacommunity.api.education.entity;

import com.manacommunity.api.education.entity.EducationEnums.AcademicYearStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@Table(name = "education_academic_years", schema = "manacommunity",
        uniqueConstraints = @UniqueConstraint(name = "uq_education_year_name", columnNames = {"institution_id", "name"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EducationAcademicYear {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "institution_id", nullable = false)
    private Long institutionId;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(nullable = false, length = 60)
    private String name;
    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;
    @Column(name = "ends_on", nullable = false)
    private LocalDate endsOn;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    @Builder.Default
    private AcademicYearStatus status = AcademicYearStatus.PLANNED;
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
