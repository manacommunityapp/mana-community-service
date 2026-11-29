package com.manacommunity.api.notification.repository;
import com.manacommunity.api.notification.entity.DeviceToken;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface DeviceTokenRepository extends JpaRepository<DeviceToken, Long> {
    List<DeviceToken> findByUserIdAndIsActiveTrue(Long userId);
    void deleteByToken(String token);
}
