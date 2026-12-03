package com.manacommunity.api.onboarding.migration.model;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "community_migration_import_batch", indexes = {
        @Index(name = "idx_migration_import_project_module", columnList = "project_id,module_key,created_at")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommunityMigrationImportBatch {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "module_key", nullable = false, length = 50)
    private String moduleKey;

    @Column(name = "file_name", nullable = false, length = 180)
    private String fileName;

    @Column(name = "sha256", nullable = false, length = 64)
    private String sha256;

    /** AES-GCM encrypted CSV. Plaintext PII is never persisted in the migration workspace. */
    @Column(name = "encrypted_csv", nullable = false, columnDefinition = "TEXT")
    private String encryptedCsv;

    @Column(name = "row_count", nullable = false)
    private long rowCount;

    @Column(name = "valid_rows", nullable = false)
    private long validRows;

    @Column(name = "error_rows", nullable = false)
    private long errorRows;

    @Column(name = "duplicate_rows", nullable = false)
    private long duplicateRows;

    @Column(name = "debit_total", precision = 19, scale = 2)
    private BigDecimal debitTotal;

    @Column(name = "credit_total", precision = 19, scale = 2)
    private BigDecimal creditTotal;

    @Column(name = "validation_errors", nullable = false, columnDefinition = "TEXT")
    private String validationErrors;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    void onCreate() { if (createdAt == null) createdAt = OffsetDateTime.now(); }
}
