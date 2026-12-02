package com.manacommunity.api.education.entity;

import com.manacommunity.api.education.entity.EducationEnums.InstitutionStatus;
import com.manacommunity.api.education.entity.EducationEnums.InstitutionType;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "education_institutions", schema = "manacommunity",
        uniqueConstraints = @UniqueConstraint(name = "uq_education_institution_community_code", columnNames = {"community_id", "code"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EducationInstitution {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(nullable = false, length = 200)
    private String name;
    @Column(nullable = false, length = 50)
    private String code;
    @Enumerated(EnumType.STRING) @Column(name = "institution_type", nullable = false, length = 30)
    private InstitutionType institutionType;
    @Column(length = 80)
    private String board;
    @Column(name = "registration_number", length = 100)
    private String registrationNumber;
    @Column(name = "contact_name", nullable = false, length = 160)
    private String contactName;
    @Column(name = "contact_email", nullable = false, length = 160)
    private String contactEmail;
    @Column(name = "contact_phone", length = 30)
    private String contactPhone;
    @Column(columnDefinition = "TEXT")
    private String address;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30)
    @Builder.Default
    private InstitutionStatus status = InstitutionStatus.PENDING_VERIFICATION;
    @Column(name = "created_by", nullable = false)
    private Long createdBy;
    @Column(name = "verified_by")
    private Long verifiedBy;
    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;
    @Column(name = "rejection_reason", length = 1000)
    private String rejectionReason;
    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private OffsetDateTime createdAt = OffsetDateTime.now();
    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private OffsetDateTime updatedAt = OffsetDateTime.now();
    @PreUpdate protected void onUpdate() { updatedAt = OffsetDateTime.now(); }
}
