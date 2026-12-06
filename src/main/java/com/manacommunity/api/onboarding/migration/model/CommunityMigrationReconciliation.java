package com.manacommunity.api.onboarding.migration.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "community_migration_reconciliation", indexes = {
        @Index(name = "idx_migration_recon_project_module", columnList = "project_id,module_key,created_at")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommunityMigrationReconciliation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "module_key", nullable = false, length = 50)
    private String moduleKey;

    @Column(name = "source_rows", nullable = false)
    private long sourceRows;

    @Column(name = "target_rows", nullable = false)
    private long targetRows;

    @Column(name = "error_rows", nullable = false)
    private long errorRows;

    @Column(name = "duplicate_rows", nullable = false)
    private long duplicateRows;

    @Column(name = "source_control_total", precision = 19, scale = 2)
    private BigDecimal sourceControlTotal;

    @Column(name = "target_control_total", precision = 19, scale = 2)
    private BigDecimal targetControlTotal;

    @Column(name = "evidence_reference", length = 500)
    private String evidenceReference;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "approved_by")
    private Long approvedBy;

    @Column(name = "approved_at")
    private OffsetDateTime approvedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    void onCreate() { if (createdAt == null) createdAt = OffsetDateTime.now(); }
}
