package com.manacommunity.api.academy.session.repository;

import com.manacommunity.api.academy.session.entity.AcademySessionEnrollment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface AcademySessionEnrollmentRepository extends JpaRepository<AcademySessionEnrollment, Long> {
    Optional<AcademySessionEnrollment> findBySessionIdAndStudentId(Long sessionId, Long studentId);
    boolean existsBySessionIdAndStudentId(Long sessionId, Long studentId);
    java.util.Optional<AcademySessionEnrollment> findByIdAndStudentId(Long id, Long studentId);
    List<AcademySessionEnrollment> findByStudentIdOrderByEnrolledAtDesc(Long studentId);

    Page<AcademySessionEnrollment> findByStudentIdOrderByEnrolledAtDesc(Long studentId, Pageable pageable);
}
