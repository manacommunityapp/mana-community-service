package com.manacommunity.api.parking.repository;

import com.manacommunity.api.parking.entity.ParkingMarketplaceListing;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ParkingMarketplaceListingRepository extends JpaRepository<ParkingMarketplaceListing, Long> {
    List<ParkingMarketplaceListing> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    Optional<ParkingMarketplaceListing> findByIdAndCommunityId(Long id, Long communityId);
}
