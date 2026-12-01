package com.manacommunity.api.booking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Immutable audit trail recording administrative overrides, cancellations,
 * hold expirations, and refund triggers on resource bookings.
 */
@Entity
@Table(name = "booking_audit_logs", indexes = {
    @Index(name = "idx_booking_audit_booking", columnList = "booking_id, created_at DESC"),
    @Index(name = "idx_booking_audit_comm", columnList = "community_id, created_at DESC")
})
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BookingAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "booking_id", nullable = false)
    private Long bookingId;

    @Column(name = "booking_number", nullable = false, length = 30)
    private String bookingNumber;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "action", nullable = false, length = 50)
    private String action;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "actor_name", length = 120)
    private String actorName;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "previous_state_json", columnDefinition = "TEXT")
    private String previousStateJson;

    @Column(name = "new_state_json", columnDefinition = "TEXT")
    private String newStateJson;

    @Column(name = "refund_order_id")
    private Long refundOrderId;

    @Column(name = "refund_amount", precision = 12, scale = 2)
    private BigDecimal refundAmount;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
