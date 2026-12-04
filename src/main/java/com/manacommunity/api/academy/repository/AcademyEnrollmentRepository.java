package com.manacommunity.api.academy.repository;

import com.manacommunity.api.academy.entity.AcademyEnrollment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AcademyEnrollmentRepository extends JpaRepository<AcademyEnrollment, Long> {
    List<AcademyEnrollment> findByUserIdOrderByEnrolledAtDesc(Long userId);
    List<AcademyEnrollment> findByProgramIdOrderByEnrolledAtAsc(Long programId);
    List<AcademyEnrollment> findByProgramIdInOrderByEnrolledAtDesc(List<Long> programIds);
    Page<AcademyEnrollment> findByUserIdOrderByEnrolledAtDesc(Long userId, Pageable pageable);
    Page<AcademyEnrollment> findByUserIdAndStatusOrderByEnrolledAtDesc(Long userId, String status, Pageable pageable);
    Optional<AcademyEnrollment> findByProgramIdAndUserId(Long programId, Long userId);
    long countByProgramId(Long programId);
    long countByProgramIdAndStatusNot(Long programId, String status);

    @Query("SELECT COUNT(e) FROM AcademyEnrollment e WHERE e.status <> 'CANCELLED' AND e.programId IN " +
            "(SELECT p.id FROM AcademyProgram p WHERE p.communityId = :communityId)")
    long countForCommunity(@Param("communityId") Long communityId);
}
