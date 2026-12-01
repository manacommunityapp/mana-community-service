package com.manacommunity.api.academy.session.repository;

import com.manacommunity.api.academy.session.entity.AcademySession;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface AcademySessionRepository extends JpaRepository<AcademySession, Long> {
    Page<AcademySession> findByCommunityIdAndStatusInOrderByStartsAtAsc(
            Long communityId, List<String> statuses, Pageable pageable);
    Page<AcademySession> findByCommunityIdAndCategoryAndStatusInOrderByStartsAtAsc(
            Long communityId, String category, List<String> statuses, Pageable pageable);
    List<AcademySession> findByInstructorIdOrderByStartsAtDesc(Long instructorId);

    Page<AcademySession> findByInstructorIdOrderByStartsAtDesc(Long instructorId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM AcademySession s WHERE s.id = :sessionId AND s.communityId = :communityId")
    Optional<AcademySession> findForUpdateByIdAndCommunityId(@Param("sessionId") Long sessionId,
                                                              @Param("communityId") Long communityId);
}
