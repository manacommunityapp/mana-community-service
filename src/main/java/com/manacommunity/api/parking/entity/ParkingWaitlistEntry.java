package com.manacommunity.api.parking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "parking_waitlist_entry")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParkingWaitlistEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "resident_name", nullable = false, length = 150)
    private String residentName;

    @Column(name = "resident_flat", length = 40)
    private String residentFlat;

    @Column(name = "vehicle_type", nullable = false, length = 20)
    @Builder.Default
    private String vehicleType = "CAR";

    @Column(name = "preferred_level", nullable = false, length = 40)
    @Builder.Default
    private String preferredLevel = "ANY";

    @Column(length = 500)
    private String notes;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "WAITING";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (status == null) status = "WAITING";
    }
}
