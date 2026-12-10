package com.manacommunity.api.offers.repository;

import com.manacommunity.api.offers.entity.CoDemandPool;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CoDemandPoolRepository extends JpaRepository<CoDemandPool, Long> {
    List<CoDemandPool> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    Optional<CoDemandPool> findByIdAndCommunityId(Long id, Long communityId);
}
