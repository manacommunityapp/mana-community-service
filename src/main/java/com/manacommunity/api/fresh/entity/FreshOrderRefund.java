package com.manacommunity.api.fresh.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Records a refund for one line of a FreshOrder, typically raised when a vendor
 * partially fulfils an order (e.g. delivered 400 g of a 500 g order item).
 */
@Entity
@Table(name = "fresh_order_refund", indexes = {
        @Index(name = "idx_for_order",  columnList = "order_id"),
        @Index(name = "idx_for_item",   columnList = "order_item_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshOrderRefund {

    public enum RefundStatus { PENDING, APPROVED, PROCESSED, REJECTED }
    public enum RefundReason { ITEM_UNAVAILABLE, PARTIAL_QUANTITY, QUALITY_ISSUE, WRONG_ITEM, OTHER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private FreshOrder order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_item_id")
    private FreshOrderItem orderItem;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private RefundReason reason = RefundReason.OTHER;

    @Column(name = "ordered_qty", nullable = false, precision = 10, scale = 3)
    private BigDecimal orderedQty;

    /** Quantity actually delivered; refund covers (orderedQty - deliveredQty). */
    @Column(name = "delivered_qty", nullable = false, precision = 10, scale = 3)
    private BigDecimal deliveredQty;

    @Column(name = "refund_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal refundAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private RefundStatus status = RefundStatus.PENDING;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "processed_at")
    private OffsetDateTime processedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() { this.updatedAt = OffsetDateTime.now(); }
}
