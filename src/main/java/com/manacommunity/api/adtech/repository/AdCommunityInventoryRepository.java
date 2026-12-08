package com.manacommunity.api.adtech.repository;

import com.manacommunity.api.adtech.entity.AdCommunityInventoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AdCommunityInventoryRepository extends JpaRepository<AdCommunityInventoryEntity, Long> {
    List<AdCommunityInventoryEntity> findByPlacementIdOrderByCommunityIdAsc(String placementId);
    Optional<AdCommunityInventoryEntity> findByCommunityIdAndPlacementId(Long communityId, String placementId);
}
