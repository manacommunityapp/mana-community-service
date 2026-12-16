package com.manacommunity.api.comm.entity;

import com.manacommunity.api.comm.util.UuidV7Generator;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(
    name = "comm_device_session",
    uniqueConstraints = @UniqueConstraint(name = "uq_comm_device_user_device", columnNames = {"user_id", "device_id"})
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommDeviceSession {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "device_id", nullable = false, length = 128)
    private String deviceId;

    @Column(nullable = false, length = 16)
    private String platform;

    @Column(name = "push_provider", nullable = false, length = 16)
    @Builder.Default
    private String pushProvider = "EXPO";

    @Column(name = "push_token", length = 512)
    private String pushToken;

    @Column(name = "app_version", length = 32)
    private String appVersion;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "last_seen_at", nullable = false)
    private LocalDateTime lastSeenAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) id = UuidV7Generator.next();
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (lastSeenAt == null) lastSeenAt = now;
    }
}
