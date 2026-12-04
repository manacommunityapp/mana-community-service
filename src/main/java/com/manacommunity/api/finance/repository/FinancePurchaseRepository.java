package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinancePurchase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinancePurchaseRepository extends JpaRepository<FinancePurchase, Long> {
    List<FinancePurchase> findByCommunityIdOrderByDocDateDesc(Long communityId);
    List<FinancePurchase> findByCommunityIdAndStatusOrderByDocDateDesc(Long communityId, String status);
    Optional<FinancePurchase> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinancePurchase> findAllByOrderByDocDateDesc();
    List<FinancePurchase> findByStatusOrderByDocDateDesc(String status);
}
