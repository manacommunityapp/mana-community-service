package com.manacommunity.api.academy.repository;

import com.manacommunity.api.academy.entity.AcademyInstructor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AcademyInstructorRepository extends JpaRepository<AcademyInstructor, Long> {
    List<AcademyInstructor> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    List<AcademyInstructor> findByCommunityIdAndStatusOrderByCreatedAtDesc(Long communityId, String status);
    Optional<AcademyInstructor> findByIdAndCommunityId(Long id, Long communityId);
    Optional<AcademyInstructor> findByCommunityIdAndUserId(Long communityId, Long userId);
    long countByCommunityIdAndStatus(Long communityId, String status);
}
