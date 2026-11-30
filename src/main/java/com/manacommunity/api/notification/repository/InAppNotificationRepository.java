package com.manacommunity.api.notification.repository;
import com.manacommunity.api.notification.entity.InAppNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
public interface InAppNotificationRepository extends JpaRepository<InAppNotification, Long> {
    List<InAppNotification> findByRecipientIdAndIsReadFalseOrderByCreatedAtDesc(Long recipientId);
    List<InAppNotification> findByRecipientIdOrderByCreatedAtDesc(Long recipientId);
    @Modifying @Query("UPDATE InAppNotification n SET n.isRead = true, n.readAt = CURRENT_TIMESTAMP WHERE n.recipientId = :uid AND n.isRead = false")
    int markAllReadForUser(@Param("uid") Long userId);
    long countByRecipientIdAndIsReadFalse(Long recipientId);
}
