package com.manacommunity.api.education.entity;

import com.manacommunity.api.education.entity.EducationEnums.VerificationStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "education_verifications", schema = "manacommunity")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EducationVerification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "institution_id", nullable = false)
    private Long institutionId;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private VerificationStatus status;
    @Column(name = "submitted_by", nullable = false)
    private Long submittedBy;
    @Column(name = "reviewed_by")
    private Long reviewedBy;
    @Column(name = "submitted_at", nullable = false, updatable = false)
    @Builder.Default
    private OffsetDateTime submittedAt = OffsetDateTime.now();
    @Column(name = "reviewed_at")
    private OffsetDateTime reviewedAt;
    @Column(name = "review_note", length = 1000)
    private String reviewNote;
}
