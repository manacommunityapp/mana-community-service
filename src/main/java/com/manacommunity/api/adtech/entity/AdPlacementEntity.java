package com.manacommunity.api.adtech.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "ad_placements", schema = "adtech")
@Getter
@Setter
@NoArgsConstructor
public class AdPlacementEntity {

    @Id
    @Column(name = "placement_id", nullable = false, length = 100)
    private String placementId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "channel", nullable = false, length = 50)
    private String channel;

    @Column(name = "supported_creative_types", nullable = false, length = 300)
    private String supportedCreativeTypes;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "width_px", nullable = false)
    private int widthPx;

    @Column(name = "height_px", nullable = false)
    private int heightPx;

    @Column(name = "minimum_cpm_paise", nullable = false)
    private long minimumCpmPaise = 5000L;

    @Column(name = "resident_action_safe", nullable = false)
    private boolean residentActionSafe = true;
}
