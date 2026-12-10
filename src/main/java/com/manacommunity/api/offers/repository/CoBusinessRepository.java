package com.manacommunity.api.offers.repository;

import com.manacommunity.api.offers.entity.CoBusiness;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CoBusinessRepository extends JpaRepository<CoBusiness, Long> {
    List<CoBusiness> findByCommunityIdAndActiveTrueOrderByName(Long communityId);
    Optional<CoBusiness> findByIdAndCommunityId(Long id, Long communityId);
}
