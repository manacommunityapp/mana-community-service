package com.manacommunity.api.parking.repository;

import com.manacommunity.api.parking.entity.ParkingSlotReservation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ParkingSlotReservationRepository extends JpaRepository<ParkingSlotReservation, Long> {
    List<ParkingSlotReservation> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    long countByCommunityIdAndStatus(Long communityId, String status);
}
