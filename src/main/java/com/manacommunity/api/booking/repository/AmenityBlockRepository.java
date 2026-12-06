package com.manacommunity.api.booking.repository;

import com.manacommunity.api.booking.entity.AmenityBlock;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AmenityBlockRepository extends JpaRepository<AmenityBlock, Long> {

    List<AmenityBlock> findByCommunityIdAndLiftedAtIsNull(Long communityId);

    List<AmenityBlock> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
}
