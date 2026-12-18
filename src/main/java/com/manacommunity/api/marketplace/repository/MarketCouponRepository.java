package com.manacommunity.api.marketplace.repository;

import com.manacommunity.api.marketplace.entity.MarketCoupon;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface MarketCouponRepository extends JpaRepository<MarketCoupon, Long> {
    Optional<MarketCoupon> findByCodeIgnoreCaseAndActiveTrue(String code);

    /**
     * Counts one redemption, but only while the usage limit still allows it. The check and the
     * increment are one statement, so two orders racing for the last use cannot both get it.
     *
     * @return 1 when the use was counted, 0 when the limit had already been reached
     */
    @Modifying
    @Query("UPDATE MarketCoupon c SET c.timesUsed = COALESCE(c.timesUsed, 0) + 1 "
            + "WHERE c.id = :id AND (c.usageLimit IS NULL OR COALESCE(c.timesUsed, 0) < c.usageLimit)")
    int incrementTimesUsed(@Param("id") Long id);
}
