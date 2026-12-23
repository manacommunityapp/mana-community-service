package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrIncomeTaxRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface HrIncomeTaxRuleRepository extends JpaRepository<HrIncomeTaxRule, Long> {
    Optional<HrIncomeTaxRule> findByFinancialYearAndRegime(String financialYear, String regime);
}
