package com.manacommunity.api.repository;

import com.manacommunity.api.model.CposCrmPipeline;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CposCrmPipelineRepository extends JpaRepository<CposCrmPipeline, Long> {
    List<CposCrmPipeline> findByCommunityIdOrderByCreatedAtAsc(Long communityId);
    Optional<CposCrmPipeline> findByIdAndCommunityId(Long id, Long communityId);
}
