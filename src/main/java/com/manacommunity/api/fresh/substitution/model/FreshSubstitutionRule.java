package com.manacommunity.api.fresh.substitution.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Maps an out-of-stock product to its ranked substitutes.
 *
 * Lower {@code priority} = preferred first (1 is the top pick).  A NULL
 * communityId means the rule applies platform-wide; a non-null communityId
 * makes it community-specific and takes precedence over the global rule.
 */
@Entity
@Table(name = "fresh_substitution_rule",
        indexes = {
                @Index(name = "idx_fsr_original",  columnList = "original_product_id"),
                @Index(name = "idx_fsr_community", columnList = "community_id")
        },
        uniqueConstraints = @UniqueConstraint(
                name = "uq_fsr_original_substitute_community",
                columnNames = {"original_product_id", "substitute_product_id", "community_id"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshSubstitutionRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** VendorProduct id of the product that may be out of stock. */
    @Column(name = "original_product_id", nullable = false)
    private Long originalProductId;

    /** VendorProduct id to offer as a substitute. */
    @Column(name = "substitute_product_id", nullable = false)
    private Long substituteProductId;

    /** 1 = first choice, 2 = second choice, … */
    @Column(nullable = false)
    @Builder.Default
    private Integer priority = 1;

    /** NULL = platform-wide; non-null = community-specific override. */
    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
