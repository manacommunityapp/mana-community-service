package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.dto.TournamentTickerView;
import com.manacommunity.api.sports.model.SportsEventStatus;
import com.manacommunity.api.sports.model.SportsTournament;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
public interface SportsTournamentRepository extends JpaRepository<SportsTournament, Long> {
    @Query("SELECT t FROM SportsTournament t WHERE t.community.id = :communityId ORDER BY t.createdAt DESC")
    List<SportsTournament> findByEventCommunityIdOrderByCreatedAtDesc(@Param("communityId") Long communityId);

    @Query("SELECT COUNT(t) > 0 FROM SportsTournament t JOIN t.sportsEvents se WHERE se.id = :eventId")
    boolean existsByEventId(@Param("eventId") Long eventId);

    @Query("SELECT DISTINCT t FROM SportsTournament t JOIN t.sportsEvents se WHERE se.id = :eventId")
    List<SportsTournament> findByEventIdList(@Param("eventId") Long eventId);

    default Optional<SportsTournament> findByEventId(Long eventId) {
        List<SportsTournament> list = findByEventIdList(eventId);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    @Query("SELECT DISTINCT t FROM SportsTournament t LEFT JOIN FETCH t.sportsEvents WHERE t.registrationStatus = :status ORDER BY t.createdAt DESC")
    List<SportsTournament> findByRegistrationStatusWithEvents(@Param("status") SportsEventStatus status);

    @Query("SELECT DISTINCT t FROM SportsTournament t LEFT JOIN FETCH t.sportsEvents se WHERE t.registrationStatus = :status AND t.community.id = :communityId ORDER BY t.createdAt DESC")
    List<SportsTournament> findByRegistrationStatusAndCommunityWithEvents(@Param("status") SportsEventStatus status, @Param("communityId") Long communityId);

    long countByRegistrationStatusIn(List<SportsEventStatus> statuses);
    long countByCommunityIdAndRegistrationStatusIn(Long communityId, List<SportsEventStatus> statuses);

    Optional<SportsTournament> findByIdAndCommunityId(Long id, Long communityId);

    @Query("SELECT t.id AS id, " +
            "       t.name AS name, " +
            "       t.registrationStatus AS registrationStatus, " +
            "       t.eventDateStart AS eventDateStart, " +
            "       t.eventDateEnd AS eventDateEnd, " +
            "       t.registrationDateStart AS registrationDateStart, " +
            "       t.registrationDateEnd AS registrationDateEnd, " +
            "       t.startTime AS startTime, " +
            "       t.dueTime AS dueTime, " +
            "       t.updatedAt AS updatedAt " +
            "FROM SportsTournament t " +
            "WHERE (:communityId IS NULL OR t.community.id = :communityId) " +
            "AND (t.registrationStatus IS NULL OR t.registrationStatus NOT IN (" +
            "    com.manacommunity.api.sports.model.SportsEventStatus.COMPLETED, " +
            "    com.manacommunity.api.sports.model.SportsEventStatus.CANCELLED, " +
            "    com.manacommunity.api.sports.model.SportsEventStatus.DRAFT" +
            ")) " +
            "AND (t.eventDateEnd IS NULL OR t.eventDateEnd >= CURRENT_DATE) " +
            "ORDER BY t.eventDateStart ASC, t.createdAt DESC")
    List<TournamentTickerView> findTickerTournaments(@Param("communityId") Long communityId);

}
