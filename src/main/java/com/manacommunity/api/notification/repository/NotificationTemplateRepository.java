package com.manacommunity.api.notification.repository;
import com.manacommunity.api.notification.entity.NotificationTemplate;
import com.manacommunity.api.notification.enums.NotificationChannel;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, Long> {
    Optional<NotificationTemplate> findByTemplateCodeAndChannelAndLanguageCode(String templateCode, NotificationChannel channel, String languageCode);
    List<NotificationTemplate> findByTemplateCodeAndIsActiveTrue(String templateCode);
}
