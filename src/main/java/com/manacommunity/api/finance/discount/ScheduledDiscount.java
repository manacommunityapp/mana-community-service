package com.manacommunity.api.finance.discount;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A discount arranged in advance for every flat's maintenance bill in one month. */
@Entity
@Table(name = "finance_scheduled_discount")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ScheduledDiscount {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    /** The month it applies to, as yyyy-MM. */
    @Column(name = "billing_month", nullable = false, length = 7)
    private String billingMonth;

    /** FIXED (rupees off each bill) or PERCENT (of the maintenance charge). */
    @Column(name = "discount_type", nullable = false, length = 10)
    private String discountType;

    @Column(name = "discount_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal discountValue;

    @Column(nullable = false, length = 200)
    private String reason;

    @Column(nullable = false)
    private boolean cancelled;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
