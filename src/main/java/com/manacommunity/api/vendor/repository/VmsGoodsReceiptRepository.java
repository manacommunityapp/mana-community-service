package com.manacommunity.api.vendor.repository;

import com.manacommunity.api.vendor.entity.VmsGoodsReceipt;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VmsGoodsReceiptRepository extends JpaRepository<VmsGoodsReceipt, Long> {
    Page<VmsGoodsReceipt> findByCommunityId(Long communityId, Pageable pageable);
    List<VmsGoodsReceipt> findByCommunityIdAndPurchaseOrderIdOrderByCreatedAtDesc(Long communityId, Long purchaseOrderId);
    List<VmsGoodsReceipt> findByPurchaseOrderId(Long purchaseOrderId);
}
