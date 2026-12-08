package com.manacommunity.api.vendor.repository;

import com.manacommunity.api.vendor.entity.VmsPurchaseOrderItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VmsPurchaseOrderItemRepository extends JpaRepository<VmsPurchaseOrderItem, Long> {
    List<VmsPurchaseOrderItem> findByPurchaseOrderIdOrderBySortOrder(Long purchaseOrderId);
}
