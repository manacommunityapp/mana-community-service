package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsPartnerRequest;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface SportsPartnerRequestRepository extends JpaRepository<SportsPartnerRequest, Long> {

    @EntityGraph(attributePaths = {
            "event", "event.sport", "community",
            "targetRegistration", "targetRegistration.user", "targetRegistration.familyMember",
            "targetRegistration.category", "targetRegistration.event",
            "requester", "requesterFamilyMember"
    })
    List<SportsPartnerRequest> findByEventIdOrderByCreatedAtDesc(Long eventId);

    @EntityGraph(attributePaths = {
            "event", "event.sport", "community",
            "targetRegistration", "targetRegistration.user", "targetRegistration.familyMember",
            "targetRegistration.category", "targetRegistration.event",
            "requester", "requesterFamilyMember"
    })
    List<SportsPartnerRequest> findByTargetRegistrationIdAndStatusOrderByCreatedAtAsc(
            Long targetRegistrationId, SportsPartnerRequest.PartnerRequestStatus status);

    @EntityGraph(attributePaths = {
            "event", "event.sport", "community",
            "targetRegistration", "targetRegistration.user", "targetRegistration.familyMember",
            "targetRegistration.category", "targetRegistration.event",
            "requester", "requesterFamilyMember"
    })
    @Query("""
        SELECT r FROM SportsPartnerRequest r
        LEFT JOIN r.requester ru
        LEFT JOIN r.targetRegistration tr
        LEFT JOIN tr.user tu
        LEFT JOIN tr.familyMember tfm
        LEFT JOIN tfm.user tfmu
        WHERE r.status <> com.manacommunity.api.sports.model.SportsPartnerRequest$PartnerRequestStatus.CANCELLED
          AND (ru.id = :userId OR tu.id = :userId OR tfmu.id = :userId)
        ORDER BY r.createdAt DESC
    """)
    List<SportsPartnerRequest> findVisibleToUser(@Param("userId") Long userId);

    @EntityGraph(attributePaths = {
            "event", "event.sport", "community",
            "targetRegistration", "targetRegistration.user", "targetRegistration.familyMember",
            "targetRegistration.category", "targetRegistration.event",
            "requester", "requesterFamilyMember"
    })
    @Query("""
        SELECT r FROM SportsPartnerRequest r
        WHERE r.requester.id = :userId
          AND r.status = :status
        ORDER BY r.createdAt DESC
    """)
    List<SportsPartnerRequest> findByRequesterIdAndStatus(
            @Param("userId") Long userId,
            @Param("status") SportsPartnerRequest.PartnerRequestStatus status);

    boolean existsByTargetRegistrationIdAndRequesterIdAndStatus(
            Long targetRegistrationId, Long requesterId, SportsPartnerRequest.PartnerRequestStatus status);

    boolean existsByTargetRegistrationIdAndRequesterFamilyMemberIdAndStatus(
            Long targetRegistrationId, Long requesterFamilyMemberId, SportsPartnerRequest.PartnerRequestStatus status);

    long countByTargetRegistrationIdAndStatus(
            Long targetRegistrationId, SportsPartnerRequest.PartnerRequestStatus status);

    /**
     * Request counts grouped by event and status, used to fold pending pairing
     * asks into the analytics partner-matching summary.
     */
    @Query("""
        SELECT r.event.id, r.status, COUNT(r)
        FROM SportsPartnerRequest r
        WHERE r.event.id IN :eventIds
        GROUP BY r.event.id, r.status
    """)
    List<Object[]> countByEventAndStatus(@Param("eventIds") Collection<Long> eventIds);

    @Query("""
        SELECT COUNT(r) > 0 FROM SportsPartnerRequest r
        WHERE r.event.id = :eventId
          AND r.requester.id = :userId
          AND r.status = com.manacommunity.api.sports.model.SportsPartnerRequest$PartnerRequestStatus.REQUESTED
    """)
    boolean hasOpenOutgoingRequestForEventByUser(
            @Param("eventId") Long eventId, @Param("userId") Long userId);

    @Query("""
        SELECT COUNT(r) > 0 FROM SportsPartnerRequest r
        WHERE r.event.id = :eventId
          AND r.requesterFamilyMember.id = :familyMemberId
          AND r.status = com.manacommunity.api.sports.model.SportsPartnerRequest$PartnerRequestStatus.REQUESTED
    """)
    boolean hasOpenOutgoingRequestForEventByFamilyMember(
            @Param("eventId") Long eventId, @Param("familyMemberId") Long familyMemberId);

    @Modifying
    @Query("""
        UPDATE SportsPartnerRequest r
        SET r.status = com.manacommunity.api.sports.model.SportsPartnerRequest$PartnerRequestStatus.DECLINED,
            r.declineReason = :reason,
            r.respondedAt = :now
        WHERE r.targetRegistration.id = :targetRegistrationId
          AND r.status = com.manacommunity.api.sports.model.SportsPartnerRequest$PartnerRequestStatus.REQUESTED
          AND r.id <> :exceptRequestId
    """)
    int declineOtherPendingRequests(
            @Param("targetRegistrationId") Long targetRegistrationId,
            @Param("exceptRequestId") Long exceptRequestId,
            @Param("reason") String reason,
            @Param("now") LocalDateTime now);
}
