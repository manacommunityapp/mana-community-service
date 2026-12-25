package com.manacommunity.api.health.intelligence.repository;

import com.manacommunity.api.health.intelligence.entity.HealthReportExtraction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface HealthReportExtractionRepository extends JpaRepository<HealthReportExtraction, Long> {
    List<HealthReportExtraction> findByTenantIdAndPatientIdOrderByCreatedAtDesc(Long tenantId, UUID patientId);
    List<HealthReportExtraction> findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(Long tenantId, Long residentUserId);
    Optional<HealthReportExtraction> findByExtractionUuid(UUID extractionUuid);
}
