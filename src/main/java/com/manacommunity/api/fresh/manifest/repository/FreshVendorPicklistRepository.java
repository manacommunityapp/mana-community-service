package com.manacommunity.api.fresh.manifest.repository;

import com.manacommunity.api.fresh.manifest.model.FreshVendorPicklist;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface FreshVendorPicklistRepository extends JpaRepository<FreshVendorPicklist, Long> {

    Optional<FreshVendorPicklist> findByVendorIdAndFulfilmentLocationIdAndDeliveryDate(
            Long vendorId, Long locationId, LocalDate date);

    List<FreshVendorPicklist> findByDeliveryDateAndStatus(
            LocalDate date, FreshVendorPicklist.PicklistStatus status);

    List<FreshVendorPicklist> findByVendorIdAndDeliveryDateBetween(
            Long vendorId, LocalDate from, LocalDate to);
}
