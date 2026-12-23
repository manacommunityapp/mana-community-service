package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrProfessionalTaxSlab;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface HrProfessionalTaxSlabRepository extends JpaRepository<HrProfessionalTaxSlab, Long> {
    List<HrProfessionalTaxSlab> findByStateCodeAndIsActiveTrueAndEffectiveFromLessThanEqual(String stateCode, LocalDate onDate);
}
