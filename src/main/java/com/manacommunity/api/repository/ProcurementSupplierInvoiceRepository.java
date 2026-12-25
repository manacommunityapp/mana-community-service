package com.manacommunity.api.repository;

import com.manacommunity.api.model.ProcurementSupplierInvoice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProcurementSupplierInvoiceRepository extends JpaRepository<ProcurementSupplierInvoice, Long> {
    List<ProcurementSupplierInvoice> findByPoIdOrderByCreatedAtDesc(Long poId);
    List<ProcurementSupplierInvoice> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    Optional<ProcurementSupplierInvoice> findByIdAndCommunityId(Long id, Long communityId);
}
