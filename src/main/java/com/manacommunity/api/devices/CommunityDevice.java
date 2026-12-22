package com.manacommunity.api.devices;

import com.manacommunity.api.model.Community;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * A society tablet that is not a gate tablet: the clubhouse counter or a lobby display.
 * New devices wait for an admin's approval; a lost one can be blocked.
 */
@Entity
@Table(
    name = "community_device",
    uniqueConstraints = @UniqueConstraint(name = "uq_community_device", columnNames = {"community_id", "device_id"})
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommunityDevice {

    public static final String PENDING = "PENDING";
    public static final String ACTIVE = "ACTIVE";
    public static final String BLOCKED = "BLOCKED";

    public static final String CLUBHOUSE_COUNTER = "CLUBHOUSE_COUNTER";
    public static final String LOBBY_DISPLAY = "LOBBY_DISPLAY";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @Column(name = "device_id", nullable = false, length = 100)
    private String deviceId;

    @Column(nullable = false, length = 30)
    private String kind;

    @Column(nullable = false, length = 100)
    private String label;

    @Builder.Default
    @Column(nullable = false, length = 20)
    private String status = PENDING;

    /** SHA-256 (hex) of the secret the device received when it registered. */
    @Column(name = "secret_hash", nullable = false, length = 64)
    private String secretHash;

    @Column(name = "registered_by")
    private Long registeredBy;

    @Builder.Default
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "status_changed_at")
    private LocalDateTime statusChangedAt;

    @Column(name = "status_changed_by")
    private Long statusChangedBy;

    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;

    public boolean isActive() {
        return ACTIVE.equals(status);
    }
}
