package com.manacommunity.api.parking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "parking_whitelist_entry")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParkingWhitelistEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "vehicle_number", nullable = false, length = 30)
    private String vehicleNumber;

    @Column(name = "owner_name", length = 150)
    private String ownerName;

    @Column(name = "flat_number", length = 40)
    private String flatNumber;

    @Column(name = "vehicle_type", nullable = false, length = 30)
    @Builder.Default
    private String vehicleType = "CAR";

    @Column(name = "valid_until")
    private Instant validUntil;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "ACTIVE";

    @Column(length = 500)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (status == null) status = "ACTIVE";
    }
}
