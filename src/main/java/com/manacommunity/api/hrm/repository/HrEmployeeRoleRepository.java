package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.enums.HrmRole;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface HrEmployeeRoleRepository extends JpaRepository<HrEmployeeRole, Long> {

    @EntityGraph(attributePaths = "employee")
    List<HrEmployeeRole> findByOrganizationIdAndEmployeeIdAndIsActiveTrue(Long orgId, Long employeeId);

    @EntityGraph(attributePaths = "employee")
    List<HrEmployeeRole> findByOrganizationIdAndIsActiveTrue(Long orgId);

    Optional<HrEmployeeRole> findByOrganizationIdAndEmployeeIdAndRoleAndIsActiveTrue(Long orgId, Long employeeId, HrmRole role);

    Optional<HrEmployeeRole> findByOrganizationIdAndEmployeeIdAndRole(Long orgId, Long employeeId, HrmRole role);

    boolean existsByOrganizationIdAndEmployeeIdAndRoleAndIsActiveTrue(Long orgId, Long employeeId, HrmRole role);

    /** Active HR roles held by any of these employee records (one person can work for several organisations). */
    List<HrEmployeeRole> findByEmployeeIdInAndIsActiveTrue(java.util.Collection<Long> employeeIds);
}
