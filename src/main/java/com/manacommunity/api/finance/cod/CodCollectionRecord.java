package com.manacommunity.api.finance.cod;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Tracks physical Cash-on-Delivery (COD) cash from doorstep collection by a rider
 * through office cash hand-in verification to bank deposit.
 */
@Entity
@Table(name = "cod_collection_record", schema = "manacommunity",
        uniqueConstraints = @UniqueConstraint(name = "uk_cod_order", columnNames = {"order_domain", "order_id"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CodCollectionRecord {

    public enum Status {
        COLLECTED_BY_RIDER,
        REMITTED_TO_HUB,
        VERIFIED_SHORT,
        DEPOSITED_TO_BANK
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    /** FRESH, COMMERCE, FOOD_ORDER, or FOOD_GROCERY */
    @Column(name = "order_domain", nullable = false, length = 30)
    private String orderDomain;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "order_reference", length = 80)
    private String orderReference;

    @Column(name = "rider_user_id")
    private Long riderUserId;

    @Column(name = "rider_name", length = 150)
    private String riderName;

    @Column(name = "delivery_batch_id")
    private Long deliveryBatchId;

    @Column(name = "expected_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal expectedAmount;

    @Column(name = "collected_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal collectedAmount = BigDecimal.ZERO;

    @Column(name = "remitted_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal remittedAmount = BigDecimal.ZERO;

    @Column(name = "variance_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal varianceAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private Status status = Status.COLLECTED_BY_RIDER;

    @Column(name = "collected_at", nullable = false)
    private LocalDateTime collectedAt;

    @Column(name = "remitted_at")
    private LocalDateTime remittedAt;

    @Column(name = "verified_by", length = 150)
    private String verifiedBy;

    @Column(name = "remittance_batch_ref", length = 80)
    private String remittanceBatchRef;

    @Column(name = "bank_deposit_ref", length = 80)
    private String bankDepositRef;

    @Column(name = "deposited_at")
    private LocalDateTime depositedAt;

    @Column(length = 300)
    private String notes;
}
