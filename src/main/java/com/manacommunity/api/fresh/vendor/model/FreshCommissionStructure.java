package com.manacommunity.api.fresh.vendor.model;

import com.manacommunity.api.vendor.entity.VmsVendor;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Per-vendor, per-category commission rate and contract window.
 *
 * A NULL categoryTag row is a vendor-level default; a non-null row overrides
 * the default for that specific product category tag.
 */
@Entity
@Table(name = "fresh_commission_structure",
        indexes = {
                @Index(name = "idx_fcs_vendor",   columnList = "vms_vendor_id"),
                @Index(name = "idx_fcs_category", columnList = "category_tag")
        },
        uniqueConstraints = @UniqueConstraint(
                name = "uq_fcs_vendor_category",
                columnNames = {"vms_vendor_id", "category_tag"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshCommissionStructure {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vms_vendor_id", nullable = false)
    private VmsVendor vendor;

    /**
     * Product category tag this rate applies to.
     * NULL means vendor-level default rate (no category override).
     */
    @Column(name = "category_tag", length = 100)
    private String categoryTag;

    /** Commission as a percentage of the sale price, e.g. 12.50 = 12.5 %. */
    @Column(name = "commission_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal commissionRate;

    @Column(name = "contract_start", nullable = false)
    private LocalDate contractStart;

    @Column(name = "contract_end")
    private LocalDate contractEnd;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() { this.updatedAt = Instant.now(); }
}
