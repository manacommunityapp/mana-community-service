package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinanceEstimate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinanceEstimateRepository extends JpaRepository<FinanceEstimate, Long> {
    List<FinanceEstimate> findByCommunityIdOrderByDocDateDesc(Long communityId);
    List<FinanceEstimate> findByCommunityIdAndStatusOrderByDocDateDesc(Long communityId, String status);
    Optional<FinanceEstimate> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinanceEstimate> findAllByOrderByDocDateDesc();
    List<FinanceEstimate> findByStatusOrderByDocDateDesc(String status);
}
