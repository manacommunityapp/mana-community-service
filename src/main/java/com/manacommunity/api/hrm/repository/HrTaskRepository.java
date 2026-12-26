package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrTask;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface HrTaskRepository extends JpaRepository<HrTask, Long> {
    @EntityGraph(attributePaths = {"assignedTo", "assignedBy"})
    List<HrTask> findByAssignedToId(Long employeeId);
    @EntityGraph(attributePaths = {"assignedTo", "assignedBy"})
    List<HrTask> findByAssignedToIdAndStatus(Long employeeId, String status);
    @EntityGraph(attributePaths = {"assignedTo", "assignedBy"})
    List<HrTask> findByOrganizationIdAndStatus(Long orgId, String status);
    org.springframework.data.domain.Page<HrTask> findByOrganizationId(Long orgId, org.springframework.data.domain.Pageable pageable);
}
