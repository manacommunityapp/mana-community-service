package com.manacommunity.api.fresh.inventory.model;

import com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Current stock snapshot: one row per (vendorProduct, fulfilmentLocation).
 *
 * This is the authoritative balance used for overselling prevention. All
 * reserve / release operations must acquire a PESSIMISTIC_WRITE lock on this
 * row before mutating quantities. The movement ledger (FreshStockMovement)
 * remains the audit trail and is written alongside every mutation here.
 */
@Entity
@Table(name = "fresh_product_stock",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_fps_product_location",
                columnNames = {"vendor_product_id", "fulfilment_location_id"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshProductStock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vendor_product_id", nullable = false)
    private VendorProduct vendorProduct;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fulfilment_location_id")
    private FreshFulfilmentLocation fulfilmentLocation;

    /** Physical quantity on hand, including reserved. */
    @Column(name = "on_hand_qty", nullable = false, precision = 12, scale = 3)
    @Builder.Default
    private BigDecimal onHandQty = BigDecimal.ZERO;

    /** Quantity held against confirmed but undelivered orders. */
    @Column(name = "reserved_qty", nullable = false, precision = 12, scale = 3)
    @Builder.Default
    private BigDecimal reservedQty = BigDecimal.ZERO;

    @Column(name = "unit_of_measure", nullable = false, length = 20)
    @Builder.Default
    private String unitOfMeasure = "KG";

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    /** Available for new orders: on-hand minus reserved. */
    public BigDecimal availableQty() {
        return onHandQty.subtract(reservedQty);
    }

    @PreUpdate
    void onUpdate() { this.updatedAt = Instant.now(); }
}
