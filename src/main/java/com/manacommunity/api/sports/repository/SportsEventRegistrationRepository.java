package com.manacommunity.api.sports.repository;
import com.manacommunity.api.sports.model.SportsEvent;


import com.manacommunity.api.sports.model.SportsEventRegistration;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SportsEventRegistrationRepository extends JpaRepository<SportsEventRegistration, Long> {
    Optional<SportsEventRegistration> findFirstByEventIdAndUserIdAndStatus(
            Long eventId, Long userId, SportsEventRegistration.RegistrationStatus status);

    boolean existsByEventIdAndUserId(Long eventId, Long userId);
    boolean existsByEventIdAndUserIdAndPlayerName(Long eventId, Long userId, String playerName);
    boolean existsByEventIdAndUserIdAndStatusIn(Long eventId, Long userId, List<SportsEventRegistration.RegistrationStatus> statuses);
    boolean existsByEventIdAndFamilyMemberIdAndStatusIn(Long eventId, Long familyMemberId, List<SportsEventRegistration.RegistrationStatus> statuses);
    boolean existsByEventIdAndPartnerIdAndStatusIn(Long eventId, Long partnerId, List<SportsEventRegistration.RegistrationStatus> statuses);
    boolean existsByEventIdAndPartnerFamilyMemberIdAndStatusIn(Long eventId, Long partnerFamilyMemberId, List<SportsEventRegistration.RegistrationStatus> statuses);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND r.user.id = :userId
          AND r.familyMember IS NULL
          AND r.status IN :statuses
          AND (:matchType IS NULL OR r.matchType IS NULL OR r.matchType = :matchType)
    """)
    boolean existsByEventIdAndUserIdAndMatchTypeAndStatusIn(
            @org.springframework.data.repository.query.Param("eventId") Long eventId,
            @org.springframework.data.repository.query.Param("userId") Long userId,
            @org.springframework.data.repository.query.Param("matchType") com.manacommunity.api.sports.model.SportsEvent.MatchFormat matchType,
            @org.springframework.data.repository.query.Param("statuses") List<SportsEventRegistration.RegistrationStatus> statuses);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND r.familyMember.id = :familyMemberId
          AND r.status IN :statuses
          AND (:matchType IS NULL OR r.matchType IS NULL OR r.matchType = :matchType)
    """)
    boolean existsByEventIdAndFamilyMemberIdAndMatchTypeAndStatusIn(
            @org.springframework.data.repository.query.Param("eventId") Long eventId,
            @org.springframework.data.repository.query.Param("familyMemberId") Long familyMemberId,
            @org.springframework.data.repository.query.Param("matchType") com.manacommunity.api.sports.model.SportsEvent.MatchFormat matchType,
            @org.springframework.data.repository.query.Param("statuses") List<SportsEventRegistration.RegistrationStatus> statuses);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND r.partner.id = :partnerId
          AND r.status IN :statuses
          AND (:matchType IS NULL OR r.matchType IS NULL OR r.matchType = :matchType)
    """)
    boolean existsByEventIdAndPartnerIdAndMatchTypeAndStatusIn(
            @org.springframework.data.repository.query.Param("eventId") Long eventId,
            @org.springframework.data.repository.query.Param("partnerId") Long partnerId,
            @org.springframework.data.repository.query.Param("matchType") com.manacommunity.api.sports.model.SportsEvent.MatchFormat matchType,
            @org.springframework.data.repository.query.Param("statuses") List<SportsEventRegistration.RegistrationStatus> statuses);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND r.partnerFamilyMember.id = :partnerFamilyMemberId
          AND r.status IN :statuses
          AND (:matchType IS NULL OR r.matchType IS NULL OR r.matchType = :matchType)
    """)
    boolean existsByEventIdAndPartnerFamilyMemberIdAndMatchTypeAndStatusIn(
            @org.springframework.data.repository.query.Param("eventId") Long eventId,
            @org.springframework.data.repository.query.Param("partnerFamilyMemberId") Long partnerFamilyMemberId,
            @org.springframework.data.repository.query.Param("matchType") com.manacommunity.api.sports.model.SportsEvent.MatchFormat matchType,
            @org.springframework.data.repository.query.Param("statuses") List<SportsEventRegistration.RegistrationStatus> statuses);

    boolean existsByUserIdAndStatusIn(Long userId, List<SportsEventRegistration.RegistrationStatus> statuses);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND r.id != :excludeRegistrationId
          AND r.partner.id = :partnerId
          AND r.partnerFamilyMember IS NULL
          AND r.status IN :statuses
          AND (:matchType IS NULL OR r.matchType IS NULL OR r.matchType = :matchType)
    """)
    boolean existsOtherActivePartnerByUserId(
            @org.springframework.data.repository.query.Param("eventId") Long eventId,
            @org.springframework.data.repository.query.Param("excludeRegistrationId") Long excludeRegistrationId,
            @org.springframework.data.repository.query.Param("partnerId") Long partnerId,
            @org.springframework.data.repository.query.Param("matchType") com.manacommunity.api.sports.model.SportsEvent.MatchFormat matchType,
            @org.springframework.data.repository.query.Param("statuses") List<SportsEventRegistration.RegistrationStatus> statuses);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND r.id != :excludeRegistrationId
          AND r.partnerFamilyMember.id = :partnerFamilyMemberId
          AND r.status IN :statuses
          AND (:matchType IS NULL OR r.matchType IS NULL OR r.matchType = :matchType)
    """)
    boolean existsOtherActivePartnerByFamilyMemberId(
            @org.springframework.data.repository.query.Param("eventId") Long eventId,
            @org.springframework.data.repository.query.Param("excludeRegistrationId") Long excludeRegistrationId,
            @org.springframework.data.repository.query.Param("partnerFamilyMemberId") Long partnerFamilyMemberId,
            @org.springframework.data.repository.query.Param("matchType") com.manacommunity.api.sports.model.SportsEvent.MatchFormat matchType,
            @org.springframework.data.repository.query.Param("statuses") List<SportsEventRegistration.RegistrationStatus> statuses);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE (
            (r.user.id = :userId AND r.familyMember IS NULL)
            OR r.partner.id = :userId
        )
        AND r.status IN :statuses
        AND (
            r.event IS NULL OR (
                (r.event.status IS NULL OR r.event.status NOT IN (
                    com.manacommunity.api.sports.model.SportsEventStatus.COMPLETED,
                    com.manacommunity.api.sports.model.SportsEventStatus.CANCELLED
                ))
                AND (r.event.eventDateEnd IS NULL OR r.event.eventDateEnd >= :today)
            )
        )
    """)
    boolean existsActivePlayerRegistrationForUser(
            @org.springframework.data.repository.query.Param("userId") Long userId,
            @org.springframework.data.repository.query.Param("statuses") List<SportsEventRegistration.RegistrationStatus> statuses,
            @org.springframework.data.repository.query.Param("today") java.time.LocalDate today);

    default boolean existsActivePlayerRegistrationForUser(Long userId, List<SportsEventRegistration.RegistrationStatus> statuses) {
        return existsActivePlayerRegistrationForUser(userId, statuses, java.time.LocalDate.now());
    }

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE (
            r.familyMember.id = :familyMemberId
            OR r.partnerFamilyMember.id = :familyMemberId
        )
        AND r.status IN :statuses
        AND (
            r.event IS NULL OR (
                (r.event.status IS NULL OR r.event.status NOT IN (
                    com.manacommunity.api.sports.model.SportsEventStatus.COMPLETED,
                    com.manacommunity.api.sports.model.SportsEventStatus.CANCELLED
                ))
                AND (r.event.eventDateEnd IS NULL OR r.event.eventDateEnd >= :today)
            )
        )
    """)
    boolean existsActiveRegistrationForFamilyMember(
            @org.springframework.data.repository.query.Param("familyMemberId") Long familyMemberId,
            @org.springframework.data.repository.query.Param("statuses") List<SportsEventRegistration.RegistrationStatus> statuses,
            @org.springframework.data.repository.query.Param("today") java.time.LocalDate today);

    default boolean existsActiveRegistrationForFamilyMember(Long familyMemberId, List<SportsEventRegistration.RegistrationStatus> statuses) {
        return existsActiveRegistrationForFamilyMember(familyMemberId, statuses, java.time.LocalDate.now());
    }
    boolean existsByFamilyMemberIdAndStatusIn(Long familyMemberId, List<SportsEventRegistration.RegistrationStatus> statuses);
    boolean existsByPartnerIdAndStatusIn(Long partnerId, List<SportsEventRegistration.RegistrationStatus> statuses);
    boolean existsByPartnerFamilyMemberIdAndStatusIn(Long partnerFamilyMemberId, List<SportsEventRegistration.RegistrationStatus> statuses);

    boolean existsByEventIdAndUserIsNullAndPlayerName(Long eventId, String playerName);
    boolean existsByUserIdAndAgeGreaterThanEqual(Long userId, Integer age);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND r.status NOT IN (com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
                               com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED)
          AND LOWER(r.playerName) = LOWER(:playerName)
          AND LOWER(r.email) = LOWER(:email)
          AND LOWER(r.flatNumber) = LOWER(:flatNumber)
          AND (:matchType IS NULL OR r.matchType IS NULL OR r.matchType = :matchType)
    """)
    boolean existsDuplicateRegistration(
            @org.springframework.data.repository.query.Param("eventId") Long eventId,
            @org.springframework.data.repository.query.Param("playerName") String playerName,
            @org.springframework.data.repository.query.Param("email") String email,
            @org.springframework.data.repository.query.Param("flatNumber") String flatNumber,
            @org.springframework.data.repository.query.Param("matchType") com.manacommunity.api.sports.model.SportsEvent.MatchFormat matchType);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) > 0 FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND r.status NOT IN (com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
                               com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED)
          AND LOWER(r.playerName) = LOWER(:playerName)
          AND LOWER(r.email) = LOWER(:email)
          AND LOWER(r.flatNumber) = LOWER(:flatNumber)
    """)
    boolean existsDuplicateRegistration(
            @org.springframework.data.repository.query.Param("eventId") Long eventId,
            @org.springframework.data.repository.query.Param("playerName") String playerName,
            @org.springframework.data.repository.query.Param("email") String email,
            @org.springframework.data.repository.query.Param("flatNumber") String flatNumber);
    long countByEventId(Long eventId);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COALESCE(SUM(CASE WHEN (r.partner.id IS NOT NULL OR r.partnerFamilyMember.id IS NOT NULL)
                                   AND r.partnerConfirmationStatus = com.manacommunity.api.sports.model.SportsEventRegistration$PartnerConfirmationStatus.CONFIRMED
                                 THEN 2L ELSE 1L END), 0L)
        FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND (r.status IS NULL OR r.status NOT IN (
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED
          ))
    """)
    long countActiveByEventId(@org.springframework.data.repository.query.Param("eventId") Long eventId);

    @org.springframework.data.jpa.repository.Query("""
        SELECT r.event.id, COALESCE(SUM(CASE WHEN (r.partner.id IS NOT NULL OR r.partnerFamilyMember.id IS NOT NULL)
                                             AND r.partnerConfirmationStatus = com.manacommunity.api.sports.model.SportsEventRegistration$PartnerConfirmationStatus.CONFIRMED
                                           THEN 2L ELSE 1L END), 0L)
        FROM SportsEventRegistration r
        WHERE r.event.id IN :eventIds
          AND (r.status IS NULL OR r.status NOT IN (
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED
          ))
        GROUP BY r.event.id
    """)
    java.util.List<Object[]> countActiveByEventIdIn(
            @org.springframework.data.repository.query.Param("eventIds") java.util.List<Long> eventIds);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    List<SportsEventRegistration> findByEventId(Long eventId);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "familyMember", "familyMember.user"})
    @org.springframework.data.jpa.repository.Query("""
        SELECT r FROM SportsEventRegistration r
        WHERE r.event.id = :eventId
          AND r.lookingForPartner = true
          AND r.partner IS NULL
          AND r.partnerFamilyMember IS NULL
          AND (r.status IS NULL OR r.status NOT IN (
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED
          ))
        ORDER BY r.registeredAt ASC
    """)
    List<SportsEventRegistration> findOpenPartnerPool(@org.springframework.data.repository.query.Param("eventId") Long eventId);

    /** Row lock used when accepting a pairing so the first acceptance wins. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT r FROM SportsEventRegistration r WHERE r.id = :id")
    Optional<SportsEventRegistration> findByIdForUpdate(@org.springframework.data.repository.query.Param("id") Long id);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    List<SportsEventRegistration> findByUserId(Long userId);

    @EntityGraph(attributePaths = {"event", "event.sport"})
    @org.springframework.data.jpa.repository.Query("""
        SELECT r FROM SportsEventRegistration r
        WHERE r.user.id = :userId
          AND (r.status IS NULL OR r.status <> com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN)
        ORDER BY r.registeredAt DESC
    """)
    Page<SportsEventRegistration> findProfileActivitiesByUserId(
            @org.springframework.data.repository.query.Param("userId") Long userId, Pageable pageable);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) FROM SportsEventRegistration r
        WHERE r.user.id = :userId
          AND (r.status IS NULL OR r.status <> com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN)
    """)
    long countProfileEventsByUserId(@org.springframework.data.repository.query.Param("userId") Long userId);

    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(DISTINCT r.event.sport.id) FROM SportsEventRegistration r
        WHERE r.user.id = :userId
          AND r.event.sport.id IS NOT NULL
          AND (r.status IS NULL OR r.status <> com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN)
    """)
    long countProfileSportsByUserId(@org.springframework.data.repository.query.Param("userId") Long userId);

    @org.springframework.data.jpa.repository.Query("""
        SELECT r.user.id, COUNT(r)
        FROM SportsEventRegistration r
        WHERE r.user.id IN :userIds
        GROUP BY r.user.id
    """)
    List<Object[]> countRegistrationsByUserIdIn(
            @org.springframework.data.repository.query.Param("userIds") List<Long> userIds);

    long countByUserId(Long userId);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    List<SportsEventRegistration> findByPartnerId(Long partnerId);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    List<SportsEventRegistration> findByPartnerIdAndPartnerConfirmationStatus(
            Long partnerId, SportsEventRegistration.PartnerConfirmationStatus partnerConfirmationStatus);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    @org.springframework.data.jpa.repository.Query("""
        SELECT r FROM SportsEventRegistration r
        WHERE (r.partner.id = :userId OR (r.partnerFamilyMember IS NOT NULL AND r.partnerFamilyMember.user.id = :userId))
          AND (:status IS NULL OR r.partnerConfirmationStatus = :status)
          AND r.status NOT IN (
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED
          )
        ORDER BY r.registeredAt DESC
    """)
    List<SportsEventRegistration> findPartnerInvitationsForUser(
            @org.springframework.data.repository.query.Param("userId") Long userId,
            @org.springframework.data.repository.query.Param("status") SportsEventRegistration.PartnerConfirmationStatus status);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    @org.springframework.data.jpa.repository.Query("""
        SELECT r FROM SportsEventRegistration r
        WHERE (r.event.tournament.id = :tournamentId OR r.event.id = :tournamentId)
          AND (r.status IS NULL OR r.status NOT IN (
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED
          ))
        ORDER BY r.registeredAt DESC
    """)
    List<SportsEventRegistration> findActiveByTournamentOrEventId(@org.springframework.data.repository.query.Param("tournamentId") Long tournamentId);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    @org.springframework.data.jpa.repository.Query("""
        SELECT r FROM SportsEventRegistration r
        WHERE r.event.id IN :eventIds
          AND (r.status IS NULL OR r.status NOT IN (
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED
          ))
        ORDER BY r.registeredAt DESC
    """)
    List<SportsEventRegistration> findActiveByEventIdIn(@org.springframework.data.repository.query.Param("eventIds") List<Long> eventIds);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    @org.springframework.data.jpa.repository.Query("""
        SELECT r FROM SportsEventRegistration r
        LEFT JOIN r.partner p
        LEFT JOIN r.partnerFamilyMember pfm
        LEFT JOIN pfm.user pfmu
        WHERE (r.event.tournament.id = :tournamentId OR r.event.id = :tournamentId)
          AND (r.user.id = :userId OR p.id = :userId OR pfmu.id = :userId)
          AND (r.status IS NULL OR r.status NOT IN (
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED
          ))
        ORDER BY r.registeredAt DESC
    """)
    List<SportsEventRegistration> findActiveByTournamentOrEventIdAndParticipantUserId(
            @org.springframework.data.repository.query.Param("tournamentId") Long tournamentId,
            @org.springframework.data.repository.query.Param("userId") Long userId);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    @org.springframework.data.jpa.repository.Query("""
        SELECT r FROM SportsEventRegistration r
        LEFT JOIN r.partner p
        LEFT JOIN r.partnerFamilyMember pfm
        LEFT JOIN pfm.user pfmu
        WHERE r.event.id IN :eventIds
          AND (r.user.id = :userId OR p.id = :userId OR pfmu.id = :userId)
          AND (r.status IS NULL OR r.status NOT IN (
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
              com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED
          ))
        ORDER BY r.registeredAt DESC
    """)
    List<SportsEventRegistration> findActiveByEventIdInAndParticipantUserId(
            @org.springframework.data.repository.query.Param("eventIds") List<Long> eventIds,
            @org.springframework.data.repository.query.Param("userId") Long userId);

    List<SportsEventRegistration> findByEventIdAndStatus(Long eventId, SportsEventRegistration.RegistrationStatus status);
    long countByEventIdAndStatus(Long eventId, SportsEventRegistration.RegistrationStatus status);

//    @org.springframework.data.jpa.repository.Query("""
//        SELECT COUNT(r) FROM SportsEventRegistration r
//        WHERE r.event.community.id = :communityId
//          AND r.event.sport.id = :sportId
//          AND r.status = :registrationStatus
//          AND r.event.registrationStatus NOT IN :excludedStatuses
//    """)
    @org.springframework.data.jpa.repository.Query("""
        SELECT COUNT(r) FROM SportsEventRegistration r
        WHERE r.event.community.id = :communityId
          AND r.event.sport.id = :sportId
          AND r.status NOT IN (com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.WITHDRAWN,
                               com.manacommunity.api.sports.model.SportsEventRegistration$RegistrationStatus.REJECTED)
    """)
    long countActiveRegistrationsForCommunityAndSport(
            @org.springframework.data.repository.query.Param("communityId") Long communityId,
            @org.springframework.data.repository.query.Param("sportId") Long sportId);
    @org.springframework.data.jpa.repository.Query("SELECT r FROM SportsEventRegistration r WHERE r.event.community.id = :communityId")
    List<SportsEventRegistration> findByCommunityId(@org.springframework.data.repository.query.Param("communityId") Long communityId);

    @EntityGraph(attributePaths = {"event", "event.sport", "user", "category", "partner", "familyMember", "familyMember.user", "partnerFamilyMember", "partnerFamilyMember.user"})
    List<SportsEventRegistration> findByEventIdAndUserId(Long eventId, Long userId);
}
