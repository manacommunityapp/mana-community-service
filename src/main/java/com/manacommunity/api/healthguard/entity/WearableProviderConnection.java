package com.manacommunity.api.healthguard.entity;

import com.manacommunity.api.security.EncryptedStringConverter;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "wearable_provider_connection", schema = "manacommunity",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "provider"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WearableProviderConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long userId;

    @Column(nullable = false, length = 40)
    private String provider;

    @Column(nullable = false, length = 32)
    private String connectionMode;

    @Column(nullable = false, length = 32)
    @Builder.Default
    private String status = "DISCONNECTED";

    @Column(length = 160)
    private String externalUserId;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "access_token_enc", columnDefinition = "text")
    private String accessToken;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "refresh_token_enc", columnDefinition = "text")
    private String refreshToken;

    private OffsetDateTime tokenExpiresAt;

    @Column(columnDefinition = "text")
    private String grantedScopes;

    @Column(length = 255)
    private String syncCursor;

    private OffsetDateTime lastSyncStartedAt;

    private OffsetDateTime lastSyncedAt;

    @Column(length = 32)
    private String lastSyncStatus;

    @Column(length = 500)
    private String lastSyncError;

    @Builder.Default
    private Long recordsSyncedTotal = 0L;

    @Column(updatable = false)
    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
