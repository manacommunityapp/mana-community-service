package com.manacommunity.api.health.intelligence.repository;

import com.manacommunity.api.health.intelligence.entity.HealthBiomarkerObservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface HealthBiomarkerObservationRepository extends JpaRepository<HealthBiomarkerObservation, Long> {
    List<HealthBiomarkerObservation> findByTenantIdAndPatientIdOrderByObservedDateDescCreatedAtDesc(Long tenantId, UUID patientId);
    List<HealthBiomarkerObservation> findByTenantIdAndPatientIdAndCategoryOrderByObservedDateDescCreatedAtDesc(Long tenantId, UUID patientId, String category);
    List<HealthBiomarkerObservation> findByTenantIdAndPatientIdAndBiomarkerCodeIgnoreCaseOrderByObservedDateAscCreatedAtAsc(Long tenantId, UUID patientId, String biomarkerCode);
    List<HealthBiomarkerObservation> findByTenantIdAndPatientIdAndObservedDateOrderByBiomarkerNameAsc(Long tenantId, UUID patientId, LocalDate observedDate);
    List<HealthBiomarkerObservation> findByTenantIdAndResidentUserIdOrderByObservedDateDescCreatedAtDesc(Long tenantId, Long residentUserId);
}
