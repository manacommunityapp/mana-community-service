package com.manacommunity.api.events.repository;

import com.manacommunity.api.events.entity.EventScheduledNotification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface EventScheduledNotificationRepository extends JpaRepository<EventScheduledNotification, Long> {

    List<EventScheduledNotification> findByEventIdOrderByCreatedAtDesc(Long eventId);

    Page<EventScheduledNotification> findByEventIdOrderByCreatedAtDesc(Long eventId, Pageable pageable);

    Page<EventScheduledNotification> findByEventIdAndStatusOrderByCreatedAtDesc(Long eventId, String status, Pageable pageable);

    long countByEventId(Long eventId);

    long countByEventIdAndStatus(Long eventId, String status);

    @Query("SELECT n FROM EventScheduledNotification n WHERE n.event.id = :eventId")
    List<EventScheduledNotification> findAllByEventId(@Param("eventId") Long eventId);

    @Query("SELECT n FROM EventScheduledNotification n JOIN FETCH n.event e LEFT JOIN FETCH e.community WHERE n.id = :id")
    Optional<EventScheduledNotification> findWithEvent(@Param("id") Long id);

    @Query("SELECT n.id FROM EventScheduledNotification n WHERE n.status = 'scheduled' AND n.scheduledAt <= :now "
            + "ORDER BY n.scheduledAt")
    List<Long> findDueIds(@Param("now") LocalDateTime now, Pageable limit);

    /** Changes the status only if it is still one of {@code from}; returns 0 when someone else got there first. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE EventScheduledNotification n SET n.status = :to, n.updatedAt = :now "
            + "WHERE n.id = :id AND n.status IN :from")
    int transition(@Param("id") Long id, @Param("from") List<String> from, @Param("to") String to,
                   @Param("now") LocalDateTime now);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE EventScheduledNotification n SET n.status = :status, n.scheduledAt = :scheduledAt, "
            + "n.sentAt = :sentAt, n.recipientsCount = :recipientsCount, n.updatedAt = :now "
            + "WHERE n.id = :id AND n.status = 'sending'")
    int finish(@Param("id") Long id, @Param("status") String status, @Param("scheduledAt") LocalDateTime scheduledAt,
               @Param("sentAt") LocalDateTime sentAt, @Param("recipientsCount") int recipientsCount,
               @Param("now") LocalDateTime now);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE EventScheduledNotification n SET n.status = 'failed', n.updatedAt = :now "
            + "WHERE n.status = 'sending' AND n.updatedAt < :startedBefore")
    int failStuck(@Param("startedBefore") LocalDateTime startedBefore, @Param("now") LocalDateTime now);
}
