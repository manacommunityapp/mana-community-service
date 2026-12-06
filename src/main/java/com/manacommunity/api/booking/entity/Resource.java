package com.manacommunity.api.booking.entity;

import com.manacommunity.api.booking.entity.enums.BookingType;
import com.manacommunity.api.booking.entity.enums.ResourceStatus;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.common.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalTime;

@Entity
@Table(name = "resource", indexes = {
        @Index(name = "idx_resource_community", columnList = "community_id"),
        @Index(name = "idx_resource_category", columnList = "category_id"),
        @Index(name = "idx_resource_status", columnList = "status"),
        @Index(name = "idx_resource_community_status", columnList = "community_id, status")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Resource extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private ResourceCategory category;

    @Column(length = 1000)
    private String description;

    @Column
    private Integer capacity;

    @Column(length = 200)
    private String location;

    @Column(length = 100)
    private String building;

    @Column(name = "booking_group_key", length = 100)
    private String bookingGroupKey;

    @Column(length = 50)
    private String floor;

    @Column
    private Double latitude;

    @Column
    private Double longitude;

    @Column(name = "open_time")
    private LocalTime openTime;

    @Column(name = "close_time")
    private LocalTime closeTime;

    @Column(name = "booking_duration_minutes")
    private Integer bookingDurationMinutes;

    @Column(name = "minimum_duration_minutes")
    private Integer minimumDurationMinutes;

    @Column(name = "maximum_duration_minutes")
    private Integer maximumDurationMinutes;

    @Column(name = "buffer_time_minutes")
    private Integer bufferTimeMinutes;

    @Column(name = "cleaning_time_minutes")
    private Integer cleaningTimeMinutes;

    @Column(name = "advance_booking_days")
    private Integer advanceBookingDays;

    @Column(name = "max_bookings_per_user")
    private Integer maxBookingsPerUser;

    @Column(name = "max_active_bookings")
    private Integer maxActiveBookings;

    /** Upcoming bookings of this resource a whole flat may hold; null or 0 means no limit. */
    @Column(name = "max_active_bookings_per_flat")
    private Integer maxActiveBookingsPerFlat;

    /** Bookings of this resource a whole flat may make for one calendar month; null or 0 means no limit. */
    @Column(name = "max_bookings_per_flat_per_month")
    private Integer maxBookingsPerFlatPerMonth;

    @Column(name = "cancellation_hours")
    private Integer cancellationHours;

    /** What a resident agrees to when booking, such as house rules; blank means none. */
    @Column(name = "terms_and_conditions", length = 4000)
    private String termsAndConditions;

    /** Cancellations a resident may make of this resource in a calendar month; null or 0 means no limit. */
    @Column(name = "max_cancellations_per_month")
    private Integer maxCancellationsPerMonth;

    /** Lets a resident hold a paid booking now and pay within {@code payLaterHours}. */
    @Column(name = "allow_pay_later", nullable = false)
    private boolean allowPayLater;

    @Column(name = "pay_later_hours")
    private Integer payLaterHours;

    @Column(name = "late_cancellation_fee_percent", precision = 5, scale = 2)
    @Builder.Default
    private java.math.BigDecimal lateCancellationFeePercent = new java.math.BigDecimal("25.00");

    @Column(name = "auto_cancel")
    @Builder.Default
    private boolean autoCancel = false;

    @Column(name = "approval_required")
    @Builder.Default
    private boolean approvalRequired = false;

    @Column(name = "deposit_required")
    @Builder.Default
    private boolean depositRequired = false;

    @Column(name = "payment_required")
    @Builder.Default
    private boolean paymentRequired = false;

    @Column(name = "allow_waitlist")
    @Builder.Default
    private boolean allowWaitlist = false;

    @Column(name = "allow_guest")
    @Builder.Default
    private boolean allowGuest = false;

    @Column(name = "qr_check_in")
    @Builder.Default
    private boolean qrCheckIn = false;

    @Column(name = "recurring_booking_allowed")
    @Builder.Default
    private boolean recurringBookingAllowed = false;

    @Column(name = "max_capacity")
    private Integer maxCapacity;

    @Enumerated(EnumType.STRING)
    @Column(name = "booking_type", length = 20)
    @Builder.Default
    private BookingType bookingType = BookingType.SLOT_BASED;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private ResourceStatus status = ResourceStatus.ACTIVE;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", insertable = false, updatable = false)
    private AppUser createdByUser;

    @Column(name = "deleted")
    @Builder.Default
    private boolean deleted = false;
}
