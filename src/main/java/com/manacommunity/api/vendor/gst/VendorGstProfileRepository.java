package com.manacommunity.api.vendor.gst;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface VendorGstProfileRepository extends JpaRepository<VendorGstProfile, Long> {
    /** Locks the profile row so two invoices never get the same number. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from VendorGstProfile p where p.vendorId = :vendorId")
    Optional<VendorGstProfile> lockForNumbering(@Param("vendorId") Long vendorId);
}
