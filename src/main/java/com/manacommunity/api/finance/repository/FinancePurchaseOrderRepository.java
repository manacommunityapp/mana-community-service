package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinancePurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinancePurchaseOrderRepository extends JpaRepository<FinancePurchaseOrder, Long> {
    List<FinancePurchaseOrder> findByCommunityIdOrderByDocDateDesc(Long communityId);
    List<FinancePurchaseOrder> findByCommunityIdAndStatusOrderByDocDateDesc(Long communityId, String status);
    Optional<FinancePurchaseOrder> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinancePurchaseOrder> findAllByOrderByDocDateDesc();
    List<FinancePurchaseOrder> findByStatusOrderByDocDateDesc(String status);
}
