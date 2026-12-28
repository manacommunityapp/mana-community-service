package com.manacommunity.api.platform.policy;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Per-resource visibility and external-participation policy backing
 * {@code manacommunity.resource_access_policy}. Defaults strictly to
 * {@code COMMUNITY_ONLY} with {@code allowExternal = false}.
 */
@Entity
@Table(
        name = "resource_access_policy",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_resource_access_policy_ref",
                columnNames = {"resource_type", "resource_id"}
        )
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ResourceAccessPolicy {

    public static final String TIER_PRIVATE = "PRIVATE";
    public static final String TIER_COMMUNITY_ONLY = "COMMUNITY_ONLY";
    public static final String TIER_INVITE_ONLY = "INVITE_ONLY";
    public static final String TIER_NETWORK_ONLY = "NETWORK_ONLY";
    public static final String TIER_PUBLIC = "PUBLIC";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "resource_type", nullable = false, length = 48)
    private String resourceType;

    @Column(name = "resource_id", nullable = false)
    private Long resourceId;

    @Column(name = "owner_community_id")
    private Long ownerCommunityId;

    @Column(name = "visibility_tier", nullable = false, length = 32)
    @Builder.Default
    private String visibilityTier = TIER_COMMUNITY_ONLY;

    @Column(name = "allow_external", nullable = false)
    @Builder.Default
    private Boolean allowExternal = false;

    @Column(name = "max_external")
    private Integer maxExternal;

    @Column(name = "allowed_cities", columnDefinition = "TEXT")
    private String allowedCities;

    @Column(name = "allowed_pincodes", columnDefinition = "TEXT")
    private String allowedPincodes;

    @Column(name = "is_promoted", nullable = false)
    @Builder.Default
    private Boolean isPromoted = false;

    @Column(name = "promotion_tier", length = 24)
    private String promotionTier;

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @PrePersist
    @PreUpdate
    void touch() {
        if (visibilityTier == null || visibilityTier.isBlank()) {
            visibilityTier = TIER_COMMUNITY_ONLY;
        }
        if (allowExternal == null) {
            allowExternal = false;
        }
        updatedAt = Instant.now();
    }
}
