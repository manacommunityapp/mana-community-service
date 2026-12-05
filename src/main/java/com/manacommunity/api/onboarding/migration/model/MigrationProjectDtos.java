package com.manacommunity.api.onboarding.migration.model;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

public final class MigrationProjectDtos {
    private MigrationProjectDtos() {}

    public record CreateRequest(
            @NotBlank String sourceSystem,
            @Min(1) int targetUnitCount,
            OffsetDateTime targetCutoverAt,
            @NotEmpty Set<@NotBlank String> modules,
            String notes) {}

    public record UpdateMilestoneRequest(
            @NotBlank String status,
            String ownerName,
            OffsetDateTime dueAt,
            String notes) {}

    public record ReconciliationRequest(
            @NotBlank String moduleKey,
            @Min(0) long sourceRows,
            @Min(0) long targetRows,
            @Min(0) long errorRows,
            @Min(0) long duplicateRows,
            BigDecimal sourceControlTotal,
            BigDecimal targetControlTotal,
            @NotBlank String evidenceReference) {}

    public record MilestoneView(String code, String title, int sequenceNo, String status,
                                String ownerName, OffsetDateTime dueAt, OffsetDateTime completedAt, String notes) {}

    public record ReconciliationView(Long id, String moduleKey, long sourceRows, long targetRows,
                                     long errorRows, long duplicateRows, BigDecimal sourceControlTotal,
                                     BigDecimal targetControlTotal, String evidenceReference,
                                     String status, Long createdBy, Long approvedBy,
                                     OffsetDateTime approvedAt, OffsetDateTime createdAt) {}

    public record ReadinessView(boolean ready, List<String> blockers) {}

    public record ImportBatchView(Long id, String moduleKey, String fileName, String sha256,
                                  long rowCount, long validRows, long errorRows, long duplicateRows,
                                  BigDecimal debitTotal, BigDecimal creditTotal, List<String> validationErrors,
                                  String status, Long createdBy, OffsetDateTime createdAt) {}

    public record ProjectView(Long id, Long communityId, String communityName, String sourceSystem,
                              int targetUnitCount, OffsetDateTime targetCutoverAt, String status,
                              Set<String> modules, String notes, OffsetDateTime createdAt,
                              List<MilestoneView> milestones, List<ReconciliationView> reconciliations,
                              ReadinessView cutoverReadiness) {}
}
