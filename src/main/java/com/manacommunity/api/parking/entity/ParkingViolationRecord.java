package com.manacommunity.api.parking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "parking_violation_record")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParkingViolationRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "spot_number", length = 30)
    private String spotNumber;

    @Column(name = "level_name", length = 40)
    private String levelName;

    @Column(name = "bay_id")
    private Long bayId;

    @Column(name = "offending_vehicle_number", nullable = false, length = 30)
    private String offendingVehicleNumber;

    @Column(name = "offender_user_id")
    private Long offenderUserId;

    @Column(name = "offender_flat", length = 40)
    private String offenderFlat;

    @Column(name = "reporter_user_id", nullable = false)
    private Long reporterUserId;

    @Column(name = "reporter_flat", length = 40)
    private String reporterFlat;

    @Column(name = "violation_type", nullable = false, length = 40)
    private String violationType;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String severity = "MODERATE";

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "REPORTED";

    @Column(name = "fine_amount_inr", precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal fineAmountInr = BigDecimal.ZERO;

    @Column(length = 500)
    private String remarks;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    @Column(name = "reported_at", nullable = false, updatable = false)
    private Instant reportedAt;

    @PrePersist
    void onCreate() {
        if (reportedAt == null) reportedAt = Instant.now();
        if (status == null) status = "REPORTED";
        if (severity == null) severity = "MODERATE";
    }
}
