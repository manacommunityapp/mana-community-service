package com.manacommunity.api.parking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "parking_swap_request")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParkingSwapRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "requester_user_id", nullable = false)
    private Long requesterUserId;

    @Column(name = "requester_name", nullable = false, length = 150)
    private String requesterName;

    @Column(name = "requester_flat", length = 40)
    private String requesterFlat;

    @Column(name = "current_spot_number", length = 30)
    private String currentSpotNumber;

    @Column(name = "current_level", length = 40)
    private String currentLevel;

    @Column(name = "target_spot_number", nullable = false, length = 30)
    private String targetSpotNumber;

    @Column(name = "target_level", length = 40)
    private String targetLevel;

    @Column(name = "target_owner_flat", nullable = false, length = 40)
    private String targetOwnerFlat;

    @Column(length = 500)
    private String reason;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "PENDING_NEIGHBOR";

    @Column(name = "responded_by_user_id")
    private Long respondedByUserId;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
        if (status == null) status = "PENDING_NEIGHBOR";
    }
}
