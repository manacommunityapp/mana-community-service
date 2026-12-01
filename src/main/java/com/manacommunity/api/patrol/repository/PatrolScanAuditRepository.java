package com.manacommunity.api.patrol.repository;

import com.manacommunity.api.patrol.entity.PatrolScanAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PatrolScanAuditRepository extends JpaRepository<PatrolScanAudit, Long> {
    Optional<PatrolScanAudit> findFirstByGuardUser_IdOrderByServerReceivedAtDesc(Long guardUserId);
    List<PatrolScanAudit> findByCommunityIdAndShiftIdOrderByServerReceivedAtAsc(Long communityId, Long shiftId);
}
