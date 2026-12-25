package com.manacommunity.api.parking.repository;

import com.manacommunity.api.parking.entity.ParkingSwapRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ParkingSwapRequestRepository extends JpaRepository<ParkingSwapRequest, Long> {
    List<ParkingSwapRequest> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    Optional<ParkingSwapRequest> findByIdAndCommunityId(Long id, Long communityId);
}
