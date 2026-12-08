package com.manacommunity.api.vendor.repository;

import com.manacommunity.api.vendor.entity.VmsGoodsReceiptItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VmsGoodsReceiptItemRepository extends JpaRepository<VmsGoodsReceiptItem, Long> {
    List<VmsGoodsReceiptItem> findByGoodsReceiptIdOrderBySortOrder(Long grnId);
}
