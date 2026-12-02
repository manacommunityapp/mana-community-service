package com.manacommunity.api.academy.repository;

import com.manacommunity.api.academy.entity.AcademyReview;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AcademyReviewRepository extends JpaRepository<AcademyReview, Long> {
    List<AcademyReview> findByProgramIdOrderByCreatedAtDesc(Long programId);
    Optional<AcademyReview> findByProgramIdAndUserId(Long programId, Long userId);
    List<AcademyReview> findByInstructorIdOrderByCreatedAtDesc(Long instructorId);
}
