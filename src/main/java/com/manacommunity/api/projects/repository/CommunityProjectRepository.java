package com.manacommunity.api.projects.repository;

import com.manacommunity.api.projects.entity.CommunityProject;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CommunityProjectRepository extends JpaRepository<CommunityProject, Long> {
    List<CommunityProject> findByCommunityIdOrderByCreatedAtDesc(Long communityId);

    Optional<CommunityProject> findByIdAndCommunityId(Long id, Long communityId);
}
