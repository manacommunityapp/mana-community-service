package com.manacommunity.api.helpdesk.repository;

import com.manacommunity.api.helpdesk.entity.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;

import java.util.List;
import java.util.Optional;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    Optional<Ticket> findByTicketNumber(String ticketNumber);

    List<Ticket> findByRaisedByIdOrderByCreatedAtDesc(Long userId);

    Page<Ticket> findByRaisedByIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    List<Ticket> findByCommunityIdOrderByCreatedAtDesc(Long communityId);

    Page<Ticket> findByCommunityIdOrderByCreatedAtDesc(Long communityId, Pageable pageable);

    @Query("SELECT t FROM Ticket t WHERE t.community.id = :communityId " +
           "AND t.status IN :statuses ORDER BY t.priority DESC, t.createdAt DESC")
    List<Ticket> findByCommunityAndStatuses(
            @Param("communityId") Long communityId,
            @Param("statuses") List<Ticket.TicketStatus> statuses);

    @Query(value = "SELECT t FROM Ticket t WHERE t.community.id = :communityId " +
            "AND t.status IN :statuses ORDER BY t.priority DESC, t.createdAt DESC",
            countQuery = "SELECT COUNT(t) FROM Ticket t WHERE t.community.id = :communityId " +
                    "AND t.status IN :statuses")
    Page<Ticket> findByCommunityAndStatuses(
            @Param("communityId") Long communityId,
            @Param("statuses") List<Ticket.TicketStatus> statuses,
            Pageable pageable);

    @Query("SELECT t FROM Ticket t WHERE t.community.id = :communityId " +
           "AND t.category = :category ORDER BY t.createdAt DESC")
    List<Ticket> findByCommunityAndCategory(
            @Param("communityId") Long communityId,
            @Param("category") Ticket.TicketCategory category);

    long countByCommunityIdAndStatus(Long communityId, Ticket.TicketStatus status);

    @Query("SELECT t.status, COUNT(t.id) FROM Ticket t WHERE t.community.id = :communityId "
            + "AND t.status IN :statuses GROUP BY t.status")
    List<Object[]> countByCommunityIdAndStatusesGrouped(
            @Param("communityId") Long communityId,
            @Param("statuses") List<Ticket.TicketStatus> statuses);

    long countByCommunityIdAndSlaStatusAndStatusIn(
            Long communityId, Ticket.SlaStatus slaStatus, List<Ticket.TicketStatus> statuses);

    long countByRaisedByIdAndStatusIn(Long userId, List<Ticket.TicketStatus> statuses);

    @Query("SELECT COUNT(t) FROM Ticket t WHERE t.raisedBy.id = :userId " +
            "AND t.status IN :statuses AND t.resolvedAt >= :since")
    long countRecentlyResolvedByResident(@Param("userId") Long userId,
                                         @Param("statuses") List<Ticket.TicketStatus> statuses,
                                         @Param("since") LocalDateTime since);

    List<Ticket> findByStatusIn(List<Ticket.TicketStatus> statuses);

    long countByAssignedToIdAndStatusIn(Long assignedToId, List<Ticket.TicketStatus> statuses);

    @org.springframework.data.jpa.repository.Query(
            "SELECT t FROM Ticket t WHERE t.community.id = :communityId AND t.createdAt >= :from AND t.createdAt < :to")
    java.util.List<com.manacommunity.api.helpdesk.entity.Ticket> findByCommunityIdAndCreatedAtBetween(
            @org.springframework.data.repository.query.Param("communityId") Long communityId,
            @org.springframework.data.repository.query.Param("from") java.time.LocalDateTime from,
            @org.springframework.data.repository.query.Param("to") java.time.LocalDateTime to);
}
