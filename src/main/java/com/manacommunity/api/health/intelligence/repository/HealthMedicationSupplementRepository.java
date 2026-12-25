package com.manacommunity.api.health.intelligence.repository;

import com.manacommunity.api.health.intelligence.entity.HealthMedicationSupplement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface HealthMedicationSupplementRepository extends JpaRepository<HealthMedicationSupplement, Long> {
    List<HealthMedicationSupplement> findByTenantIdAndPatientIdOrderByIsActiveDescStartDateDesc(Long tenantId, UUID patientId);
    List<HealthMedicationSupplement> findByTenantIdAndResidentUserIdOrderByIsActiveDescStartDateDesc(Long tenantId, Long residentUserId);
    Optional<HealthMedicationSupplement> findByItemUuid(UUID itemUuid);
}
