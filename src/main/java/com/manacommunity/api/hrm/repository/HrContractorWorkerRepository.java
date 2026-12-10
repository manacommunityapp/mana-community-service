package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrContractorWorker;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface HrContractorWorkerRepository extends JpaRepository<HrContractorWorker, Long> {
    List<HrContractorWorker> findByOrganizationId(Long organizationId);
    List<HrContractorWorker> findByAgencyId(Long agencyId);
    Optional<HrContractorWorker> findByWorkerCode(String workerCode);
    Optional<HrContractorWorker> findByFaceEmbeddingHash(String hash);

    @Query("SELECT w FROM HrContractorWorker w JOIN FETCH w.agency a " +
           "WHERE a.communityId = :communityId AND a.isActive = true AND w.status = 'ACTIVE' " +
           "AND w.dpdpConsentSigned = true AND w.embeddingVectorB64 IS NOT NULL")
    List<HrContractorWorker> findBiometricEnrolledByCommunityId(@Param("communityId") Long communityId);
}
