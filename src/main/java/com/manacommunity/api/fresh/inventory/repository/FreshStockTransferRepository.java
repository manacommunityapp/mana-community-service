package com.manacommunity.api.fresh.inventory.repository;

import com.manacommunity.api.fresh.inventory.model.FreshStockTransfer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FreshStockTransferRepository extends JpaRepository<FreshStockTransfer, Long> {
    Optional<FreshStockTransfer> findByTransferRef(String transferRef);
    List<FreshStockTransfer> findAllByOrderByCreatedAtDesc();
}
