package com.manacommunity.api.delivery.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Append-only audit and tracking timeline event for a {@link ShipmentEntity}.
 */
@Entity
@Table(name = "shipment_scan_event", schema = "manacommunity")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentScanEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_uid", nullable = false, unique = true, length = 64)
    private String eventUid;

    @Column(name = "shipment_pk_id", nullable = false)
    private Long shipmentPkId;

    @Column(name = "shipment_id", nullable = false, length = 64)
    private String shipmentId;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "label", nullable = false, length = 160)
    private String label;

    @Column(name = "actor_role", nullable = false, length = 24)
    private String actorRole;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "actor_name", length = 160)
    private String actorName;

    @Column(name = "scanner_mode", length = 32)
    private String scannerMode;

    @Column(name = "location_label", length = 160)
    private String locationLabel;

    @Column(name = "occurred_at", nullable = false)
    @Builder.Default
    private LocalDateTime occurredAt = LocalDateTime.now();

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "is_staff_only", nullable = false)
    @Builder.Default
    private boolean staffOnly = false;

    @Column(name = "idempotency_key", unique = true, length = 120)
    private String idempotencyKey;

    @PrePersist
    protected void onCreate() {
        if (occurredAt == null) occurredAt = LocalDateTime.now();
    }
}
