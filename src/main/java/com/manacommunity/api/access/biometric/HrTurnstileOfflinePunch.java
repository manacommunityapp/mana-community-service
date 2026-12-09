package com.manacommunity.api.access.biometric;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "hr_turnstile_offline_punch")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HrTurnstileOfflinePunch {

    @Id
    @Column(name = "punch_uuid", length = 64)
    private String punchUuid;

    @Column(name = "turnstile_identifier", nullable = false, length = 60)
    private String turnstileIdentifier;

    @Column(name = "face_embedding_hash", nullable = false, length = 256)
    private String faceEmbeddingHash;

    @Column(name = "punch_type", nullable = false, length = 30)
    private String punchType;

    @Column(name = "confidence_score", precision = 5, scale = 4)
    private BigDecimal confidenceScore;

    @Column(name = "device_timestamp", nullable = false)
    private LocalDateTime deviceTimestamp;

    @Column(name = "synced_at")
    @Builder.Default
    private LocalDateTime syncedAt = LocalDateTime.now();

    @Column(name = "decision", nullable = false, length = 30)
    private String decision;

    @Column(name = "device_id", length = 120)
    private String deviceId;

    @Column(name = "device_signature", length = 128)
    private String deviceSignature;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;
}
