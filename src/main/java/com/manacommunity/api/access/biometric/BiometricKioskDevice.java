package com.manacommunity.api.access.biometric;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "biometric_kiosk_device")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BiometricKioskDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_id", nullable = false, unique = true, length = 120)
    private String deviceId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "turnstile_identifier", nullable = false, length = 100)
    private String turnstileIdentifier;

    @Column(name = "device_name", nullable = false, length = 150)
    private String deviceName;

    @Column(name = "hmac_secret", nullable = false, length = 128)
    private String hmacSecret;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "attested_by_user_id")
    private Long attestedByUserId;

    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;

    @Column(name = "created_at")
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
