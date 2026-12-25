package com.manacommunity.api.healthguard.repository;

import com.manacommunity.api.healthguard.entity.EmergencyIncident;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.IncidentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface EmergencyIncidentRepository extends JpaRepository<EmergencyIncident, Long> {
    List<EmergencyIncident> findByUserIdAndStatusIn(Long userId, List<IncidentStatus> statuses);
    Optional<EmergencyIncident> findFirstByUserIdAndStatusInAndTriggeredAtAfterOrderByTriggeredAtDesc(
            Long userId, List<IncidentStatus> statuses, LocalDateTime since);
    List<EmergencyIncident> findByUserIdOrderByTriggeredAtDesc(Long userId);
    Optional<EmergencyIncident> findByIncidentUuid(String incidentUuid);
    Optional<EmergencyIncident> findByIdAndUserId(Long id, Long userId);

    @Query("SELECT i FROM EmergencyIncident i, AppUser u WHERE u.id = i.userId AND u.community.id = :communityId AND i.status IN :statuses ORDER BY i.triggeredAt DESC")
    List<EmergencyIncident> findForSociety(@Param("communityId") Long communityId, @Param("statuses") List<IncidentStatus> statuses);

    @Query("SELECT i FROM EmergencyIncident i, AppUser u WHERE i.id = :id AND u.id = i.userId AND u.community.id = :communityId")
    Optional<EmergencyIncident> findInSociety(@Param("id") Long id, @Param("communityId") Long communityId);

    List<EmergencyIncident> findByStatusAndTriggeredAtBefore(IncidentStatus status, LocalDateTime threshold);
}
