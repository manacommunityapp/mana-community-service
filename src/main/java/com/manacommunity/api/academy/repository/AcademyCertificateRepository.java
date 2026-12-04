package com.manacommunity.api.academy.repository;

import com.manacommunity.api.academy.entity.AcademyCertificate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AcademyCertificateRepository extends JpaRepository<AcademyCertificate, Long> {
    List<AcademyCertificate> findByUserIdAndRevokedFalseOrderByIssueDateDesc(Long userId);
    Optional<AcademyCertificate> findByEnrollmentId(Long enrollmentId);
    Optional<AcademyCertificate> findByIdAndCommunityId(Long id, Long communityId);
    Optional<AcademyCertificate> findByCertificateNumber(String certificateNumber);
    Optional<AcademyCertificate> findByVerificationHash(String verificationHash);
    long countByCommunityIdAndRevokedFalse(Long communityId);
}
