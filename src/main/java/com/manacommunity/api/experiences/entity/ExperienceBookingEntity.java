package com.manacommunity.api.experiences.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "experience_bookings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExperienceBookingEntity {

    @Id
    @Column(name = "booking_id", length = 64)
    private String bookingId;

    @Column(name = "experience_id", nullable = false, length = 64)
    private String experienceId;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "resident_name", length = 120)
    private String residentName;

    @Column(name = "resident_phone", length = 30)
    private String residentPhone;

    @Column(name = "ticket_type", nullable = false, length = 30)
    @Builder.Default
    private String ticketType = "GENERAL";

    @Column(name = "attendee_count", nullable = false)
    @Builder.Default
    private Integer attendeeCount = 1;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(name = "original_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal originalAmount = BigDecimal.ZERO;

    @Column(name = "discount_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal discountAmount = BigDecimal.ZERO;

    @Column(name = "coupon_code", length = 40)
    private String couponCode;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "CONFIRMED";

    @Column(name = "booked_at", length = 40)
    private String bookedAt;

    @Column(name = "qr_data", length = 255)
    private String qrData;

    @Column(name = "refund_status", nullable = false, length = 30)
    @Builder.Default
    private String refundStatus = "NONE";

    @Column(name = "checked_in", nullable = false)
    @Builder.Default
    private Boolean checkedIn = false;

    @Column(name = "checked_in_at", length = 40)
    private String checkedInAt;

    @Column(name = "family_members_json", columnDefinition = "TEXT")
    private String familyMembersJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
