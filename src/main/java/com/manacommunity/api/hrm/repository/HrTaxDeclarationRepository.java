package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrTaxDeclaration;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface HrTaxDeclarationRepository extends JpaRepository<HrTaxDeclaration, Long> {
    Optional<HrTaxDeclaration> findByEmployeeIdAndFinancialYear(Long employeeId, String financialYear);
}
