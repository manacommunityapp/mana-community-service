package com.manacommunity.api.onboarding.migration.repository;

import com.manacommunity.api.onboarding.migration.model.CommunityMigrationMilestone;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CommunityMigrationMilestoneRepository extends JpaRepository<CommunityMigrationMilestone, Long> {
    List<CommunityMigrationMilestone> findByProjectIdOrderBySequenceNo(Long projectId);
    Optional<CommunityMigrationMilestone> findByProjectIdAndCode(Long projectId, String code);
}
