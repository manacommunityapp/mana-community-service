package com.manacommunity.api.parking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "parking_marketplace_booking")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParkingMarketplaceBooking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "listing_id", nullable = false)
    private Long listingId;

    @Column(name = "spot_number", nullable = false, length = 30)
    private String spotNumber;

    @Column(name = "level_name", nullable = false, length = 40)
    private String levelName;

    @Column(name = "owner_flat", nullable = false, length = 40)
    private String ownerFlat;

    @Column(name = "owner_name", nullable = false, length = 150)
    private String ownerName;

    @Column(name = "borrower_user_id", nullable = false)
    private Long borrowerUserId;

    @Column(name = "borrower_flat", nullable = false, length = 40)
    private String borrowerFlat;

    @Column(name = "borrower_name", nullable = false, length = 150)
    private String borrowerName;

    @Column(name = "vehicle_number", nullable = false, length = 30)
    private String vehicleNumber;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "total_days", nullable = false)
    @Builder.Default
    private Integer totalDays = 1;

    @Column(name = "total_amount_inr", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal totalAmountInr = BigDecimal.ZERO;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "CONFIRMED";

    @Column(name = "anpr_whitelisted", nullable = false)
    @Builder.Default
    private boolean anprWhitelisted = true;

    @Column(name = "booking_code", nullable = false, length = 40)
    private String bookingCode;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (status == null) status = "CONFIRMED";
    }
}
