package com.manacommunity.api.fresh.manifest.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Daily pack list sent to a vendor before the morning cut-off.
 * One row per (vendor × fulfilmentLocation × date); status lifecycle:
 * DRAFT → RELEASED → ACKNOWLEDGED.
 */
@Entity
@Table(name = "fresh_vendor_picklist",
        indexes = {
                @Index(name = "idx_fvpl_vendor",   columnList = "vendor_id"),
                @Index(name = "idx_fvpl_date",     columnList = "delivery_date"),
                @Index(name = "idx_fvpl_location", columnList = "fulfilment_location_id")
        },
        uniqueConstraints = @UniqueConstraint(
                name = "uq_fvpl_vendor_location_date",
                columnNames = {"vendor_id", "fulfilment_location_id", "delivery_date"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshVendorPicklist {

    public enum PicklistStatus { DRAFT, RELEASED, ACKNOWLEDGED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** VmsVendor id. */
    @Column(name = "vendor_id", nullable = false)
    private Long vendorId;

    @Column(name = "fulfilment_location_id")
    private Long fulfilmentLocationId;

    @Column(name = "delivery_date", nullable = false)
    private LocalDate deliveryDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private PicklistStatus status = PicklistStatus.DRAFT;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @OneToMany(mappedBy = "picklist", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<FreshPicklistItem> items = new ArrayList<>();

    @PreUpdate
    void onUpdate() { this.updatedAt = Instant.now(); }
}
