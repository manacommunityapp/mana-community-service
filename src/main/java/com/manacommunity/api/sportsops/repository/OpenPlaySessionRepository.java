package com.manacommunity.api.sportsops.repository;

import com.manacommunity.api.sportsops.entity.OpenPlaySession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface OpenPlaySessionRepository extends JpaRepository<OpenPlaySession, Long> {
    List<OpenPlaySession> findByCommunityIdAndStatus(Long communityId, String status);
    List<OpenPlaySession> findByCommunityId(Long communityId);
    List<OpenPlaySession> findByStatusOrderBySessionDateAscStartTimeAsc(String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM OpenPlaySession s WHERE s.id = :id")
    Optional<OpenPlaySession> findByIdForUpdate(@Param("id") Long id);
}
