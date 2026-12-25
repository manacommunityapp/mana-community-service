package com.manacommunity.api.parking.repository;

import com.manacommunity.api.parking.entity.ParkingMarketplaceBooking;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ParkingMarketplaceBookingRepository extends JpaRepository<ParkingMarketplaceBooking, Long> {
    List<ParkingMarketplaceBooking> findByCommunityIdAndBorrowerUserIdOrderByCreatedAtDesc(Long communityId, Long borrowerUserId);
}
