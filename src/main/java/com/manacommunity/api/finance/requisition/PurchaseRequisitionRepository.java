package com.manacommunity.api.finance.requisition;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PurchaseRequisitionRepository extends JpaRepository<PurchaseRequisition, Long> {
    List<PurchaseRequisition> findByCommunityIdOrderByRequestedAtDesc(Long communityId);

    Optional<PurchaseRequisition> findByIdAndCommunityId(Long id, Long communityId);
}
