package com.manacommunity.api.parking.repository;

import com.manacommunity.api.parking.entity.ParkingWhitelistEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ParkingWhitelistEntryRepository extends JpaRepository<ParkingWhitelistEntry, Long> {
    List<ParkingWhitelistEntry> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
}
