package com.manacommunity.api.parking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "parking_marketplace_listing")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParkingMarketplaceListing {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "spot_id")
    private Long spotId;

    @Column(name = "spot_number", nullable = false, length = 30)
    private String spotNumber;

    @Column(name = "level_name", nullable = false, length = 40)
    private String levelName;

    @Column(name = "spot_type", nullable = false, length = 20)
    @Builder.Default
    private String spotType = "CAR";

    @Column(name = "has_ev_charger", nullable = false)
    @Builder.Default
    private boolean hasEvCharger = false;

    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;

    @Column(name = "owner_name", nullable = false, length = 150)
    private String ownerName;

    @Column(name = "owner_flat", nullable = false, length = 40)
    private String ownerFlat;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "pricing_type", nullable = false, length = 30)
    @Builder.Default
    private String pricingType = "DAILY_RATE";

    @Column(name = "rate_inr", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal rateInr = BigDecimal.ZERO;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "AVAILABLE";

    @Column(length = 500)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (status == null) status = "AVAILABLE";
    }
}
