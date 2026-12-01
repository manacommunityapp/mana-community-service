package com.manacommunity.api.experiences.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "experience_refunds")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExperienceRefundEntity {

    @Id
    @Column(name = "refund_id", length = 64)
    private String refundId;

    @Column(name = "booking_id", nullable = false, length = 64)
    private String bookingId;

    @Column(name = "user_id")
    private Long userId;

    @Column(columnDefinition = "TEXT")
    private String reason;

    @Column(name = "amount_requested", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal amountRequested = BigDecimal.ZERO;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "REQUESTED";

    @Column(name = "requested_at", length = 40)
    private String requestedAt;

    @Column(name = "estimated_days", nullable = false)
    @Builder.Default
    private Integer estimatedDays = 5;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
