package com.manacommunity.api.booking.repository;

import com.manacommunity.api.booking.entity.Coupon;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface CouponRepository extends JpaRepository<Coupon, Long> {

    Optional<Coupon> findByCodeAndIsActiveTrue(String code);

    List<Coupon> findByCommunityIdAndIsActiveTrueOrderByCreatedAtDesc(Long communityId);

    Page<Coupon> findByCommunityIdAndIsActiveTrueOrderByCreatedAtDesc(Long communityId, Pageable pageable);
}
