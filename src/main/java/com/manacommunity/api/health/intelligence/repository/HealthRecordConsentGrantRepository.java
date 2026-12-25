package com.manacommunity.api.health.intelligence.repository;

import com.manacommunity.api.health.intelligence.entity.HealthRecordConsentGrant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface HealthRecordConsentGrantRepository extends JpaRepository<HealthRecordConsentGrant, Long> {
    List<HealthRecordConsentGrant> findByTenantIdAndOwnerUserIdOrderByCreatedAtDesc(Long tenantId, Long ownerUserId);
    List<HealthRecordConsentGrant> findByTenantIdAndPatientIdAndRevokedFalseOrderByCreatedAtDesc(Long tenantId, UUID patientId);
    List<HealthRecordConsentGrant> findByTenantIdAndGranteeUserIdAndRevokedFalseOrderByCreatedAtDesc(Long tenantId, Long granteeUserId);
    Optional<HealthRecordConsentGrant> findByGrantUuid(UUID grantUuid);
}
