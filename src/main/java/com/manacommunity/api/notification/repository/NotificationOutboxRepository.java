package com.manacommunity.api.notification.repository;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.enums.DeliveryStatus;
import com.manacommunity.api.notification.enums.NotificationPriority;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
public interface NotificationOutboxRepository extends JpaRepository<NotificationOutbox, Long> {
    @Query("SELECT n FROM NotificationOutbox n WHERE n.status = 'QUEUED' AND n.priority = :p AND (n.nextAttemptAt IS NULL OR n.nextAttemptAt <= :now) ORDER BY n.createdAt ASC")
    List<NotificationOutbox> findPendingByPriority(@Param("p") NotificationPriority p, @Param("now") LocalDateTime now);
    @Query("SELECT n FROM NotificationOutbox n WHERE n.status = 'QUEUED' AND (n.nextAttemptAt IS NULL OR n.nextAttemptAt <= :now) ORDER BY n.priority ASC, n.createdAt ASC")
    List<NotificationOutbox> findAllPending(@Param("now") LocalDateTime now);
    @Query("SELECT COUNT(n) FROM NotificationOutbox n WHERE n.recipientId = :uid AND n.status = 'QUEUED' AND n.createdAt >= :since")
    long countRecentForUser(@Param("uid") Long userId, @Param("since") LocalDateTime since);
    Optional<NotificationOutbox> findByDeduplicationKey(String deduplicationKey);
}
