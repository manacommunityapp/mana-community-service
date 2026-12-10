package com.manacommunity.api.vendor.repository;

import com.manacommunity.api.vendor.entity.VmsRating;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Optional;

public interface VmsRatingRepository extends JpaRepository<VmsRating, Long> {
    Page<VmsRating> findByVendorIdAndStatus(Long vendorId, String status, Pageable pageable);
    Optional<VmsRating> findByVendorIdAndUserIdAndBookingId(Long vendorId, Long userId, Long bookingId);
    Optional<VmsRating> findByIdAndVendorId(Long id, Long vendorId);

    @Query("SELECT AVG(r.overallRating) FROM VmsRating r WHERE r.vendor.id = :vendorId AND r.status = 'PUBLISHED'")
    BigDecimal findAverageRatingByVendorId(@Param("vendorId") Long vendorId);

    long countByVendorIdAndStatus(Long vendorId, String status);

    @Query("SELECT r FROM VmsRating r WHERE r.vendor.id IN :vendorIds AND r.community.id IN :communityIds AND r.status = 'PUBLISHED'")
    Page<VmsRating> findPublishedByVendorIdsAndCommunityIds(
            @Param("vendorIds") Collection<Long> vendorIds,
            @Param("communityIds") Collection<Long> communityIds,
            Pageable pageable);

    @Query("SELECT AVG(r.overallRating) FROM VmsRating r WHERE r.vendor.id IN :vendorIds AND r.community.id IN :communityIds AND r.status = 'PUBLISHED'")
    BigDecimal findAverageRatingAcrossVendorsAndCommunities(
            @Param("vendorIds") Collection<Long> vendorIds,
            @Param("communityIds") Collection<Long> communityIds);

    @Query("SELECT COUNT(r) FROM VmsRating r WHERE r.vendor.id IN :vendorIds AND r.community.id IN :communityIds AND r.status = 'PUBLISHED'")
    long countPublishedAcrossVendorsAndCommunities(
            @Param("vendorIds") Collection<Long> vendorIds,
            @Param("communityIds") Collection<Long> communityIds);
}
