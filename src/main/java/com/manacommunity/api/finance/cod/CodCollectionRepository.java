package com.manacommunity.api.finance.cod;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CodCollectionRepository extends JpaRepository<CodCollectionRecord, Long> {

    Optional<CodCollectionRecord> findByOrderDomainAndOrderId(String orderDomain, Long orderId);

    List<CodCollectionRecord> findByCommunityIdOrderByCollectedAtDesc(Long communityId);

    List<CodCollectionRecord> findByCommunityIdAndStatusOrderByCollectedAtDesc(
            Long communityId, CodCollectionRecord.Status status);
}
