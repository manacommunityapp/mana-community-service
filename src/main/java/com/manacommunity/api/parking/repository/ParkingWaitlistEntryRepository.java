package com.manacommunity.api.parking.repository;

import com.manacommunity.api.parking.entity.ParkingWaitlistEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ParkingWaitlistEntryRepository extends JpaRepository<ParkingWaitlistEntry, Long> {
    List<ParkingWaitlistEntry> findByCommunityIdAndStatusOrderByCreatedAtAsc(Long communityId, String status);
    Optional<ParkingWaitlistEntry> findByIdAndCommunityId(Long id, Long communityId);
    long countByCommunityIdAndStatus(Long communityId, String status);
}
