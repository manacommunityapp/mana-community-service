package com.manacommunity.api.patrol.repository;

import com.manacommunity.api.patrol.entity.PatrolCheckpointNode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PatrolCheckpointNodeRepository extends JpaRepository<PatrolCheckpointNode, Long> {
    List<PatrolCheckpointNode> findByCommunityIdAndRouteNameAndIsActiveTrueOrderBySequenceOrderAsc(
            Long communityId, String routeName);

    Optional<PatrolCheckpointNode> findByCommunityIdAndRouteNameAndSequenceOrder(
            Long communityId, String routeName, Integer sequenceOrder);
}
