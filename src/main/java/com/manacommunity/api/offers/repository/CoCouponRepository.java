package com.manacommunity.api.offers.repository;

import com.manacommunity.api.offers.entity.CoCoupon;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CoCouponRepository extends JpaRepository<CoCoupon, Long> {
    List<CoCoupon> findByCommunityIdAndActiveTrueOrderByValidUntil(Long communityId);
    Optional<CoCoupon> findByCommunityIdAndCodeIgnoreCase(Long communityId, String code);
    Optional<CoCoupon> findByIdAndCommunityId(Long id, Long communityId);
}
