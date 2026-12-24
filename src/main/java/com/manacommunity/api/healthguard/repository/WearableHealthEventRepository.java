package com.manacommunity.api.healthguard.repository;

import com.manacommunity.api.healthguard.entity.WearableHealthEvent;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.WearableEventType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface WearableHealthEventRepository extends JpaRepository<WearableHealthEvent, Long> {
    List<WearableHealthEvent> findByUserIdOrderByEventAtDesc(Long userId);
    List<WearableHealthEvent> findByUserIdAndEventAtAfterOrderByEventAtDesc(Long userId, LocalDateTime since);
    List<WearableHealthEvent> findByUserIdAndEventTypeOrderByEventAtDesc(Long userId, WearableEventType eventType);
    List<WearableHealthEvent> findAllByEventTypeAndEventAtAfterOrderByEventAtDesc(WearableEventType eventType, LocalDateTime since);

    @Query("SELECT e FROM WearableHealthEvent e, AppUser u WHERE u.id = e.userId AND u.community.id = :communityId AND e.eventAt > :since ORDER BY e.eventAt DESC")
    List<WearableHealthEvent> findForSociety(@Param("communityId") Long communityId, @Param("since") LocalDateTime since);
}
