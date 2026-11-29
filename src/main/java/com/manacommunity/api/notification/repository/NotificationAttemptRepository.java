package com.manacommunity.api.notification.repository;
import com.manacommunity.api.notification.entity.NotificationAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface NotificationAttemptRepository extends JpaRepository<NotificationAttempt, Long> {
    List<NotificationAttempt> findByOutboxIdOrderByAttemptNumberAsc(Long outboxId);
    int countByOutboxId(Long outboxId);
}
