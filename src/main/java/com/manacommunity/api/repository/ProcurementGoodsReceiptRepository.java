package com.manacommunity.api.repository;

import com.manacommunity.api.model.ProcurementGoodsReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProcurementGoodsReceiptRepository extends JpaRepository<ProcurementGoodsReceipt, Long> {
    List<ProcurementGoodsReceipt> findByPoIdOrderByCreatedAtDesc(Long poId);
    List<ProcurementGoodsReceipt> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
}
