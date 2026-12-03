package com.manacommunity.api.onboarding.migration.model;

import com.manacommunity.api.model.Community;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

@Entity
@Table(name = "community_migration_project")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommunityMigrationProject {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @Column(name = "source_system", nullable = false, length = 120)
    private String sourceSystem;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "community_migration_project_module", joinColumns = @JoinColumn(name = "project_id"))
    @Column(name = "module_key", nullable = false, length = 50)
    @Builder.Default
    private Set<String> modules = new LinkedHashSet<>();

    @Column(name = "target_unit_count", nullable = false)
    private int targetUnitCount;

    @Column(name = "target_cutover_at")
    private OffsetDateTime targetCutoverAt;

    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private String status = "PLANNING";

    @Column(name = "notes", length = 2000)
    private String notes;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() { updatedAt = OffsetDateTime.now(); }
}
