package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrAttendanceZone;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface HrAttendanceZoneRepository extends JpaRepository<HrAttendanceZone, Long> {
    List<HrAttendanceZone> findByCommunityIdAndIsActiveTrue(Long communityId);
    List<HrAttendanceZone> findByOrganizationIdAndIsActiveTrue(Long organizationId);
}
