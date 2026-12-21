package com.manacommunity.api.food.entity;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "order_refund")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderRefund {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long communityId;
    private Long orderId;
    private String orderType;
    private Long userId;
    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcType(com.manacommunity.api.common.persistence.PostgresEnumText.class) // stored as a Postgres enum
    @Column(columnDefinition = "refund_trigger", name = "trigger_type")
    private RefundTrigger triggerType;
    private BigDecimal amount;
    private String itemDetails;
    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcType(com.manacommunity.api.common.persistence.PostgresEnumText.class)
    @Column(columnDefinition = "refund_status")
    private RefundStatus status;
    private boolean autoApproved;
    private Long reviewedBy;
    private Instant reviewedAt;
    private Instant processedAt;
    private String notes;
    private String photoEvidenceUrl;
    private String refundChannel;
    private Integer slaDays;
    private Instant createdAt;

    public enum RefundTrigger { OUT_OF_STOCK, SUBSTITUTION_REJECTED, LATE_DELIVERY, QUALITY_ISSUE, WRONG_ITEM, CANCELLED_BY_VENDOR, MANUAL }
    public enum RefundStatus { INITIATED, APPROVED, PROCESSED, REJECTED }
}
