package com.manacommunity.api.onboarding.migration.repository;

import com.manacommunity.api.onboarding.migration.model.CommunityMigrationImportBatch;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface CommunityMigrationImportBatchRepository extends JpaRepository<CommunityMigrationImportBatch, Long> {
    List<CommunityMigrationImportBatch> findByProjectIdOrderByCreatedAtDesc(Long projectId);
    List<CommunityMigrationImportBatch> findByProjectIdAndModuleKeyOrderByCreatedAtDesc(Long projectId, String moduleKey);
}
