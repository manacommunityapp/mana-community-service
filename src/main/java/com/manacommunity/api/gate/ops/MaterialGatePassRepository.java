package com.manacommunity.api.gate.ops;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MaterialGatePassRepository extends JpaRepository<MaterialGatePass, Long> {

    List<MaterialGatePass> findByCommunityIdOrderByCreatedAtDesc(Long communityId);

    List<MaterialGatePass> findByCommunityIdAndRequestedByOrderByCreatedAtDesc(Long communityId, Long requestedBy);

    Optional<MaterialGatePass> findByCommunityIdAndPassCode(Long communityId, String passCode);

    boolean existsByCommunityIdAndPassCode(Long communityId, String passCode);
}
