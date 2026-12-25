package com.manacommunity.api.parking.repository;

import com.manacommunity.api.parking.entity.ParkingViolationRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ParkingViolationRecordRepository extends JpaRepository<ParkingViolationRecord, Long> {
    List<ParkingViolationRecord> findByCommunityIdOrderByReportedAtDesc(Long communityId);
    long countByCommunityId(Long communityId);
    long countByCommunityIdAndStatus(Long communityId, String status);
}
