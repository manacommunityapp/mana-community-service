package com.manacommunity.api.notification.repository;
import com.manacommunity.api.notification.entity.NotificationPreference;
import com.manacommunity.api.notification.enums.NotificationCategory;
import com.manacommunity.api.notification.enums.NotificationChannel;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, Long> {
    List<NotificationPreference> findByUserId(Long userId);
    Optional<NotificationPreference> findByUserIdAndChannelAndCategory(Long userId, NotificationChannel channel, NotificationCategory category);
}
