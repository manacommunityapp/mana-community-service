package com.manacommunity.api.events.entity;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.manacommunity.api.events.enums.RegistrationSource;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

@Entity
@Table(name = "event_booking_registrations")
@EntityListeners(AuditingEntityListener.class)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EventBookingRegistration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reg_code", unique = true, length = 100)
    private String regCode;

    @Column(name = "activity_id", length = 100)
    private String activityId;

    /**
     * ID of the parent community / top-level event this registration belongs to.
     * Stored so that {@code GET /api/events/registrations/my} can return it
     * for frontend deduplication (same-pooja, different-day blocking).
     */
    @Column(name = "main_event_id")
    private Long mainEventId;

    @Column(name = "activity_title", nullable = false, length = 255)
    private String activityTitle;

    @Column(name = "category", length = 50)
    private String category;

    @Column(name = "pass_type", length = 100)
    private String passType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private AppUser user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id")
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private Community community;

    @Column(name = "participant_name", nullable = false, length = 255)
    private String participantName;

    @Column(name = "gotram", length = 100)
    private String gotram;

    @Column(name = "attending_devotees", columnDefinition = "TEXT")
    private String attendingDevotees;

    @Column(name = "members_json", columnDefinition = "TEXT")
    private String membersJson;

    @Column(name = "devotee_count")
    @Builder.Default
    private Integer devoteeCount = 1;

    @Column(name = "event_date", length = 50)
    private String eventDate;

    @Column(name = "event_time", length = 100)
    private String eventTime;

    @Column(name = "venue", length = 255)
    private String venue;

    @Column(name = "booking_fee")
    @Builder.Default
    private Double bookingFee = 0.0;

    @Column(name = "payment_status", length = 30)
    @Builder.Default
    private String paymentStatus = "PAID";

    @Column(name = "payment_receipt_url", length = 1000)
    private String paymentReceiptUrl;

    @Column(name = "transaction_id", length = 100)
    private String transactionId;

    @Column(name = "payment_method", length = 50)
    private String paymentMethod;

    /** FK to unified payment_order table — null for free/waived registrations. */
    @Column(name = "payment_order_id")
    private Long paymentOrderId;

    @Column(name = "status", length = 30)
    @Builder.Default
    private String status = "CONFIRMED";

    @Column(name = "qr_code_url", length = 500)
    private String qrCodeUrl;

    // ── Admin / audit fields ──────────────────────────────────────────────────

    /** How this booking was created: SELF (normal user), ADMIN (on behalf), IMPORT (bulk). */
    @Enumerated(EnumType.STRING)
    @Column(name = "registration_source", length = 20, nullable = false)
    @Builder.Default
    private RegistrationSource registrationSource = RegistrationSource.SELF;

    /** ID of the admin who created this booking when registrationSource = ADMIN. Null for SELF bookings. */
    @Column(name = "registered_by")
    private Long registeredBy;

    /** True when the admin bypassed capacity or duplicate-registration checks (adminOverride=true). */
    @Column(name = "override_used", nullable = false)
    @Builder.Default
    private Boolean overrideUsed = false;

    /** Free-text reason the admin gave for overriding normal booking rules. */
    @Column(name = "override_reason", columnDefinition = "TEXT")
    private String overrideReason;

    /** Reservation ID obtained from the /reserve endpoint before booking. Not persisted here — carried transiently. */
    @Transient
    private Long reservationId;

    /** Schedule ID of the specific slot being booked. Not persisted here — derived from the reservation. */
    @Transient
    private Long scheduleId;

    /** Activity type sent by frontend (e.g. "LUNCH_DINNER"). Not persisted — used for routing only. */
    @Transient
    private String activityType;

    /** LunchDinner / meal slot id sent by frontend. Not persisted — used for routing meal registrations. */
    @Transient
    private Long lunchDinnerId;

    @Column(name = "phone", length = 50)
    private String phone;

    @Column(name = "email", length = 255)
    private String email;

    @Column(name = "ticket_type", length = 30)
    private String ticketType;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "agreed")
    @Builder.Default
    private Boolean agreed = false;

    @Column(name = "checked_in")
    @Builder.Default
    private Boolean checkedIn = false;

    @Column(name = "checked_in_at")
    private LocalDateTime checkedInAt;

    @Column(name = "cancellation_reason", length = 500)
    private String cancellationReason;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /** ID of the user who created this registration (auto-set by Spring Data auditing). */
    @CreatedBy
    @Column(name = "created_by", updatable = false)
    private Long createdBy;

    /** ID of the user who last modified this registration (auto-set by Spring Data auditing). */
    @LastModifiedBy
    @Column(name = "updated_by")
    private Long updatedBy;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (overrideUsed == null) {
            overrideUsed = false;
        }
        if (registrationSource == null) {
            registrationSource = RegistrationSource.SELF;
        }
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
