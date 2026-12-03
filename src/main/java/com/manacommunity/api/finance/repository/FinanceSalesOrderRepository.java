package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinanceSalesOrder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinanceSalesOrderRepository extends JpaRepository<FinanceSalesOrder, Long> {
    List<FinanceSalesOrder> findByCommunityIdOrderByDocDateDesc(Long communityId);
    List<FinanceSalesOrder> findByCommunityIdAndStatusOrderByDocDateDesc(Long communityId, String status);
    Optional<FinanceSalesOrder> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinanceSalesOrder> findAllByOrderByDocDateDesc();
    List<FinanceSalesOrder> findByStatusOrderByDocDateDesc(String status);
}
