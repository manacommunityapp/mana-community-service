package com.manacommunity.api.rbac.review;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AccessReviewRepository extends JpaRepository<AccessReview, Long> {

    /** Holds the row, so that decisions and the end of the review happen one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM AccessReview r WHERE r.id = :id")
    Optional<AccessReview> findForChange(@Param("id") Long id);

    boolean existsByCommunityIdAndFinishedAtIsNull(Long communityId);

    /** The open one first. */
    @Query("""
            SELECT r FROM AccessReview r WHERE r.communityId = :communityId
            ORDER BY CASE WHEN r.finishedAt IS NULL THEN 0 ELSE 1 END, r.startedAt DESC, r.id DESC LIMIT 11
            """)
    List<AccessReview> findLatest(@Param("communityId") Long communityId);

    @Query("""
            SELECT r.id FROM AccessReview r WHERE r.finishedAt IS NULL
              AND ((r.reminders < 1 AND r.dueOn <= :soon) OR (r.reminders < 2 AND r.dueOn < :today))
            """)
    List<Long> findToRemind(@Param("today") LocalDate today, @Param("soon") LocalDate soon);
}
