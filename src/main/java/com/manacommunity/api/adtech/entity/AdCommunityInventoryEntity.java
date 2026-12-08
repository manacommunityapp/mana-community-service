package com.manacommunity.api.adtech.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "ad_community_inventory", schema = "adtech",
       uniqueConstraints = @UniqueConstraint(columnNames = {"community_id", "placement_id"}))
@Getter
@Setter
@NoArgsConstructor
public class AdCommunityInventoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "placement_id", nullable = false, length = 100)
    private String placementId;

    @Column(name = "participation_status", nullable = false, length = 30)
    private String participationStatus = "PENDING";

    @Column(name = "minimum_cpm_paise")
    private Long minimumCpmPaise;

    @Column(name = "available_from")
    private Instant availableFrom;

    @Column(name = "available_until")
    private Instant availableUntil;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
