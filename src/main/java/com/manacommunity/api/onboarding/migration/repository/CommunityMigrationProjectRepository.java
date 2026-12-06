package com.manacommunity.api.onboarding.migration.repository;

import com.manacommunity.api.onboarding.migration.model.CommunityMigrationProject;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CommunityMigrationProjectRepository extends JpaRepository<CommunityMigrationProject, Long> {
    List<CommunityMigrationProject> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    Optional<CommunityMigrationProject> findByIdAndCommunityId(Long id, Long communityId);
}
