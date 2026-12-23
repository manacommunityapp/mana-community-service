package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrIncomeTaxSlab;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HrIncomeTaxSlabRepository extends JpaRepository<HrIncomeTaxSlab, Long> {
    List<HrIncomeTaxSlab> findByFinancialYearAndRegimeOrderByLowerLimitAsc(String financialYear, String regime);
}
