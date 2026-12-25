package com.manacommunity.api.health.intelligence.entity;

import com.manacommunity.api.model.common.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "health_record_consent_grant", schema = "manacommunity")
@Data
@EqualsAndHashCode(callSuper = false)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthRecordConsentGrant extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "grant_uuid", nullable = false, unique = true)
    @Builder.Default
    private UUID grantUuid = UUID.randomUUID();

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;

    @Column(name = "grantee_user_id")
    private Long granteeUserId;

    @Column(name = "grantee_name", nullable = false, length = 200)
    private String granteeName;

    @Column(name = "grantee_role", nullable = false, length = 40)
    private String granteeRole;

    @Column(name = "allowed_scopes", nullable = false, length = 500)
    private String allowedScopes;

    @Column(nullable = false, length = 300)
    private String purpose;

    @Column(name = "valid_from", nullable = false)
    @Builder.Default
    private LocalDateTime validFrom = LocalDateTime.now();

    @Column(name = "valid_until")
    private LocalDateTime validUntil;

    @Column(nullable = false)
    @Builder.Default
    private Boolean revoked = false;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;
}
