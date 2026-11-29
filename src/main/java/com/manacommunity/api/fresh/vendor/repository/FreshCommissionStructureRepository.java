package com.manacommunity.api.fresh.vendor.repository;

import com.manacommunity.api.fresh.vendor.model.FreshCommissionStructure;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FreshCommissionStructureRepository extends JpaRepository<FreshCommissionStructure, Long> {

    List<FreshCommissionStructure> findByVendorIdAndIsActiveTrue(Long vendorId);

    /** Category-specific rate first; falls back to the vendor-default (categoryTag IS NULL) row. */
    Optional<FreshCommissionStructure> findByVendorIdAndCategoryTagAndIsActiveTrue(
            Long vendorId, String categoryTag);

    Optional<FreshCommissionStructure> findByVendorIdAndCategoryTagIsNullAndIsActiveTrue(Long vendorId);
}
