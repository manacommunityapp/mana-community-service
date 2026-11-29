package com.manacommunity.api.staff.repository;

import com.manacommunity.api.staff.entity.StaffAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StaffAssignmentRepository extends JpaRepository<StaffAssignment, Long> {
    List<StaffAssignment> findByStaffIdAndIsActiveTrue(Long staffId);
    List<StaffAssignment> findByCommunityIdAndIsActiveTrue(Long communityId);
    Optional<StaffAssignment> findByStaffIdAndCommunityIdAndIsActiveTrue(Long staffId, Long communityId);
}
