package com.manacommunity.api.health.intelligence.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "health_ai_session", schema = "manacommunity")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HealthAiSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_uuid", nullable = false, unique = true)
    @Builder.Default
    private UUID sessionUuid = UUID.randomUUID();

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "resident_user_id", nullable = false)
    private Long residentUserId;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(length = 200)
    private String title;

    @Column(name = "ai_consent_acked", nullable = false)
    @Builder.Default
    private Boolean aiConsentAcked = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
