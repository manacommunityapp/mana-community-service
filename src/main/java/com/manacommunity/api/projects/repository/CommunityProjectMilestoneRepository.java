package com.manacommunity.api.projects.repository;

import com.manacommunity.api.projects.entity.CommunityProjectMilestone;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface CommunityProjectMilestoneRepository extends JpaRepository<CommunityProjectMilestone, Long> {
    List<CommunityProjectMilestone> findByProjectIdInOrderByDueDateAscIdAsc(Collection<Long> projectIds);
}
