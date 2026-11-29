package com.manacommunity.api.fresh.inventory.repository;

import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FreshProductStockRepository extends JpaRepository<FreshProductStock, Long> {

    Optional<FreshProductStock> findByVendorProductIdAndFulfilmentLocationId(
            Long vendorProductId, Long fulfilmentLocationId);

    Optional<FreshProductStock> findByVendorProductIdAndFulfilmentLocationIsNull(
            Long vendorProductId);

    /** Acquires a row-level write lock before the caller reads balances. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM FreshProductStock s WHERE s.vendorProduct.id = :vpId AND s.fulfilmentLocation.id = :locId")
    Optional<FreshProductStock> lockByProductAndLocation(
            @Param("vpId") Long vendorProductId,
            @Param("locId") Long locationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM FreshProductStock s WHERE s.vendorProduct.id = :vpId AND s.fulfilmentLocation IS NULL")
    Optional<FreshProductStock> lockByProductNoLocation(@Param("vpId") Long vendorProductId);

    List<FreshProductStock> findByVendorProductId(Long vendorProductId);
}
