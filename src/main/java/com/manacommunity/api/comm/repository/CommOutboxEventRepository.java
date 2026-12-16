package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommOutboxEvent;
import com.manacommunity.api.comm.entity.CommOutboxEventId;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface CommOutboxEventRepository extends JpaRepository<CommOutboxEvent, CommOutboxEventId> {

    @Query("""
            SELECT e FROM CommOutboxEvent e
            WHERE e.status = 'PENDING'
              AND (e.nextAttemptAt IS NULL OR e.nextAttemptAt <= :now)
            ORDER BY e.createdAt ASC
            """)
    List<CommOutboxEvent> findDuePending(@Param("now") LocalDateTime now, Pageable pageable);
}
