package com.manacommunity.api.socialhub.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@IdClass(SocialCircleLegacyMapId.class)
@Table(name = "social_circle_legacy_map", schema = "manacommunity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SocialCircleLegacyMap {

    @Id
    @Column(name = "source_system", nullable = false, length = 30)
    private String sourceSystem;

    @Id
    @Column(name = "source_id", nullable = false)
    private Long sourceId;

    @Column(name = "circle_id", nullable = false)
    private Long circleId;

    @Column(name = "migrated_at", nullable = false)
    private OffsetDateTime migratedAt;

    @Column(name = "migration_batch", nullable = false, length = 80)
    private String migrationBatch;
}
