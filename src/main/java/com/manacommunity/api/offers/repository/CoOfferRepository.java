package com.manacommunity.api.offers.repository;

import com.manacommunity.api.offers.entity.CoOffer;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface CoOfferRepository extends JpaRepository<CoOffer, Long> {
    List<CoOffer> findByCommunityIdAndActiveTrueOrderByValidUntil(Long communityId);
    Optional<CoOffer> findByIdAndCommunityId(Long id, Long communityId);

    /** Locked so two residents cannot both take the last voucher. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CoOffer o where o.id = :id and o.communityId = :communityId")
    Optional<CoOffer> lockForClaim(@Param("id") Long id, @Param("communityId") Long communityId);
}
