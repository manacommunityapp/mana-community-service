package com.manacommunity.api.onboarding.migration.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "community_migration_milestone", uniqueConstraints =
        @UniqueConstraint(name = "uq_migration_project_milestone", columnNames = {"project_id", "code"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommunityMigrationMilestone {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "title", nullable = false, length = 160)
    private String title;

    @Column(name = "sequence_no", nullable = false)
    private int sequenceNo;

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "PLANNED";

    @Column(name = "owner_name", length = 120)
    private String ownerName;

    @Column(name = "due_at")
    private OffsetDateTime dueAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "updated_by", nullable = false)
    private Long updatedBy;

    @Column(name = "notes", length = 2000)
    private String notes;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void onWrite() { updatedAt = OffsetDateTime.now(); }
}
