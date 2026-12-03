package com.manacommunity.api.onboarding.migration.repository;

import com.manacommunity.api.onboarding.migration.model.CommunityMigrationReconciliation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CommunityMigrationReconciliationRepository extends JpaRepository<CommunityMigrationReconciliation, Long> {
    List<CommunityMigrationReconciliation> findByProjectIdOrderByCreatedAtDesc(Long projectId);
    Optional<CommunityMigrationReconciliation> findFirstByProjectIdAndModuleKeyOrderByCreatedAtDesc(Long projectId, String moduleKey);
}
