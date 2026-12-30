package com.manacommunity.api.offers.repository;

import com.manacommunity.api.offers.entity.CoClaim;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CoClaimRepository extends JpaRepository<CoClaim, Long> {
    List<CoClaim> findByUserIdAndCommunityIdOrderByClaimedAtDesc(Long userId, Long communityId);
    Optional<CoClaim> findByOfferIdAndUserId(Long offerId, Long userId);
    Optional<CoClaim> findByIdAndCommunityId(Long id, Long communityId);
    Optional<CoClaim> findByVoucherCodeAndCommunityId(String voucherCode, Long communityId);
    long countByOfferId(Long offerId);
    List<CoClaim> findByCommunityIdAndRedeemedAtIsNotNullOrderByRedeemedAtDesc(Long communityId);
}
