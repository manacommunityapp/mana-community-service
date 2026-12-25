package com.manacommunity.api.health.intelligence.repository;

import com.manacommunity.api.health.intelligence.entity.BiomarkerReferenceRange;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface BiomarkerReferenceRangeRepository extends JpaRepository<BiomarkerReferenceRange, Long> {
    List<BiomarkerReferenceRange> findByBiomarkerCodeOrderByRangeTierAscSexAsc(String biomarkerCode);
    List<BiomarkerReferenceRange> findByBiomarkerCodeIn(List<String> biomarkerCodes);
}
