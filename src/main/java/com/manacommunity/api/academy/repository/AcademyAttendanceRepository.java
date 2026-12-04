package com.manacommunity.api.academy.repository;

import com.manacommunity.api.academy.entity.AcademyAttendance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AcademyAttendanceRepository extends JpaRepository<AcademyAttendance, Long> {
    List<AcademyAttendance> findByProgramIdOrderByCheckInTimeDesc(Long programId);
    List<AcademyAttendance> findByEnrollmentIdOrderByCheckInTimeDesc(Long enrollmentId);
    Optional<AcademyAttendance> findFirstByEnrollmentIdAndSessionIdOrderByIdDesc(Long enrollmentId, Long sessionId);
    long countByEnrollmentIdAndStatus(Long enrollmentId, String status);
}
