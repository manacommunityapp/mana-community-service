package com.manacommunity.api.delivery.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Seller dispatch batch manifest grouping dual-scanned shipments for courier pickup or gate check-in.
 */
@Entity
@Table(name = "shipment_batch", schema = "manacommunity")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShipmentBatchEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id", nullable = false, unique = true, length = 64)
    private String batchId;

    @Column(name = "manifest_code", nullable = false, unique = true, length = 64)
    private String manifestCode;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "vendor_id", nullable = false)
    private Long vendorId;

    @Column(name = "vendor_name", nullable = false, length = 200)
    private String vendorName;

    @Column(name = "route_label", nullable = false, length = 200)
    private String routeLabel;

    @Column(name = "carrier_code", length = 40)
    private String carrierCode;

    @Column(name = "carrier_name", nullable = false, length = 120)
    private String carrierName;

    @Column(name = "required_count", nullable = false)
    @Builder.Default
    private int requiredCount = 0;

    @Column(name = "scanned_count", nullable = false)
    @Builder.Default
    private int scannedCount = 0;

    @Column(name = "exception_count", nullable = false)
    @Builder.Default
    private int exceptionCount = 0;

    @Column(name = "total_cod_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal totalCodAmount = BigDecimal.ZERO;

    @Column(name = "status", nullable = false, length = 32)
    @Builder.Default
    private String status = "DRAFT";

    @Column(name = "pickup_agent_name", length = 160)
    private String pickupAgentName;

    @Column(name = "pickup_agent_device_id", length = 120)
    private String pickupAgentDeviceId;

    @Column(name = "handover_notes", length = 500)
    private String handoverNotes;

    @Column(name = "handed_over_at")
    private LocalDateTime handedOverAt;

    @Column(name = "manifest_document_url", length = 500)
    private String manifestDocumentUrl;

    @Column(name = "idempotency_key", unique = true, length = 120)
    private String idempotencyKey;

    @Column(name = "handover_idempotency_key", unique = true, length = 120)
    private String handoverIdempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (totalCodAmount == null) totalCodAmount = BigDecimal.ZERO;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
