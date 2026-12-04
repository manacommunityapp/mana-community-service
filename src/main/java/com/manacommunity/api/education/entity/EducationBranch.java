package com.manacommunity.api.education.entity;

import com.manacommunity.api.education.entity.EducationEnums.BranchStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "education_branches", schema = "manacommunity",
        uniqueConstraints = @UniqueConstraint(name = "uq_education_branch_code", columnNames = {"institution_id", "code"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EducationBranch {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "institution_id", nullable = false)
    private Long institutionId;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(nullable = false, length = 40)
    private String code;
    @Column(nullable = false, length = 160)
    private String name;
    @Column(columnDefinition = "TEXT")
    private String address;
    @Column(length = 80)
    private String city;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    @Builder.Default
    private BranchStatus status = BranchStatus.ACTIVE;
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
