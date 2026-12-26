package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrExpenseClaim;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HrExpenseClaimRepository extends JpaRepository<HrExpenseClaim, Long> {
    Page<HrExpenseClaim> findByEmployeeId(Long employeeId, Pageable pageable);
    @EntityGraph(attributePaths = "employee")
    Page<HrExpenseClaim> findByOrganizationIdAndStatus(Long orgId, String status, Pageable pageable);
    List<HrExpenseClaim> findByEmployeeIdAndOrganizationIdAndStatusAndReimbursedInPayrollIdIsNull(
            Long employeeId, Long organizationId, String status);
    List<HrExpenseClaim> findByReimbursedInPayrollId(Long payrollRunId);
}
