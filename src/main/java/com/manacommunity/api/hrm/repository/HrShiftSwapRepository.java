package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrShiftSwapRequest;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HrShiftSwapRepository extends JpaRepository<HrShiftSwapRequest, Long> {
    @EntityGraph(attributePaths = {"requesterEmployee", "targetEmployee"})
    List<HrShiftSwapRequest> findByRequesterEmployeeId(Long employeeId);
    @EntityGraph(attributePaths = {"requesterEmployee", "targetEmployee"})
    List<HrShiftSwapRequest> findByTargetEmployeeIdAndStatus(Long employeeId, String status);
    @EntityGraph(attributePaths = {"requesterEmployee", "targetEmployee"})
    List<HrShiftSwapRequest> findByOrganizationIdAndStatus(Long orgId, String status);
}
