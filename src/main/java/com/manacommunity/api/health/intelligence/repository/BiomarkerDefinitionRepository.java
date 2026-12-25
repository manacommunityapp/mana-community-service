package com.manacommunity.api.health.intelligence.repository;

import com.manacommunity.api.health.intelligence.entity.BiomarkerDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BiomarkerDefinitionRepository extends JpaRepository<BiomarkerDefinition, Long> {
    List<BiomarkerDefinition> findByIsActiveTrueOrderByCategoryAscNameAsc();
    List<BiomarkerDefinition> findByCategoryAndIsActiveTrueOrderByNameAsc(String category);
    Optional<BiomarkerDefinition> findByCodeIgnoreCase(String code);
}
