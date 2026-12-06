package com.manacommunity.api.booking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A resident or whole flat the office has stopped from booking amenities, for one amenity or all of them. */
@Entity
@Table(name = "amenity_block")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class AmenityBlock {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "resident_id", nullable = false)
    private Long residentId;

    @Column(name = "resident_name", length = 150)
    private String residentName;

    @Column(name = "flat_no", length = 40)
    private String flatNo;

    @Column(length = 50)
    private String tower;

    /** When true, everyone in the same flat is held to the block, not only the named resident. */
    @Column(name = "whole_flat", nullable = false)
    private boolean wholeFlat;

    /** Null blocks every amenity. */
    @Column(name = "resource_id")
    private Long resourceId;

    @Column(name = "resource_name", length = 150)
    private String resourceName;

    @Column(nullable = false, length = 300)
    private String reason;

    /** The last day of the block; null means until the office lifts it. */
    @Column(name = "blocked_until")
    private LocalDate blockedUntil;

    @Column(name = "created_by", length = 150)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "lifted_at")
    private LocalDateTime liftedAt;

    @Column(name = "lifted_by", length = 150)
    private String liftedBy;
}
