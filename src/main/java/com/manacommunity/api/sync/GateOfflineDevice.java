package com.manacommunity.api.sync;

import com.manacommunity.api.model.Community;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "gate_offline_device",
    uniqueConstraints = @UniqueConstraint(name = "uq_gate_offline_device", columnNames = {"community_id", "device_id"})
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GateOfflineDevice {

    public static final String ACTIVE = "ACTIVE";
    public static final String BLOCKED = "BLOCKED";
    /** A new tablet waiting for an admin to approve it. */
    public static final String PENDING = "PENDING";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @Column(name = "device_id", nullable = false, length = 100)
    private String deviceId;

    @Column(name = "gate_name", nullable = false, length = 100)
    private String gateName;

    @Column(name = "signing_secret", nullable = false, length = 255)
    private String signingSecret;

    @Builder.Default
    @Column(nullable = false, length = 20)
    private String status = ACTIVE;

    @Builder.Default
    @Column(name = "last_seq", nullable = false)
    private Long lastSeq = 0L;

    @Builder.Default
    @Column(name = "roster_version", nullable = false)
    private Long rosterVersion = 1L;

    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;

    @Builder.Default
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    /** Null until an admin assigns a gate; before that, gateName is only what the tablet reported. */
    @Column(name = "gate_assigned_at")
    private LocalDateTime gateAssignedAt;

    @Column(name = "gate_assigned_by")
    private Long gateAssignedBy;

    /** When an admin last blocked or unblocked the tablet, and who did. */
    @Column(name = "status_changed_at")
    private LocalDateTime statusChangedAt;

    @Column(name = "status_changed_by")
    private Long statusChangedBy;

    /** The guard who last used the tablet; signed out everywhere when the tablet is blocked. */
    @Column(name = "last_user_id")
    private Long lastUserId;

    public boolean isActive() {
        return ACTIVE.equalsIgnoreCase(status);
    }

    public boolean isPending() {
        return PENDING.equalsIgnoreCase(status);
    }

    public void requireActive() {
        if (isPending()) throw new GateTabletPendingException(deviceId);
        if (!isActive()) throw new GateTabletBlockedException();
    }

    public boolean isGateAssigned() {
        return gateAssignedAt != null;
    }
}
