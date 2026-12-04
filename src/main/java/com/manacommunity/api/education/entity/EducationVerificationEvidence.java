package com.manacommunity.api.education.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "education_verification_evidence", schema = "manacommunity",
        uniqueConstraints = @UniqueConstraint(name = "uq_education_verification_media", columnNames = {"verification_id", "media_id"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EducationVerificationEvidence {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "verification_id", nullable = false)
    private Long verificationId;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(name = "media_id", nullable = false)
    private UUID mediaId;
    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private OffsetDateTime createdAt = OffsetDateTime.now();
}
