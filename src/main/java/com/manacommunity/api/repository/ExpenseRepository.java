package com.manacommunity.api.repository;

import com.manacommunity.api.model.Expense;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    // ── Listing (community-scoped) ──────────────────────────────────────────
    Page<Expense> findByCommunityIdOrderByCreatedAtDesc(Long communityId, Pageable pageable);

    Page<Expense> findByCommunityIdAndStatusOrderByCreatedAtDesc(
            Long communityId, String status, Pageable pageable);

    // ── Safe single-row fetch (prevents cross-community access) ──────────────
    Optional<Expense> findByIdAndCommunityId(Long id, Long communityId);

    /**
     * Moves an expense out of PENDING. Changes nothing, and returns 0, when it was already decided, so two people
     * approving at the same moment cannot bill the residents twice.
     */
    @Modifying
    @Query("update Expense e set e.status = :status, e.updatedAt = :now where e.id = :id and upper(e.status) = 'PENDING'")
    int decide(@Param("id") Long id, @Param("status") String status, @Param("now") LocalDateTime now);

    // ── Dashboard summary aggregates ────────────────────────────────────────
    long countByCommunityId(Long communityId);

    long countByCommunityIdAndStatus(Long communityId, String status);

    @Query("select coalesce(sum(e.amount), 0) from Expense e where e.community.id = :communityId")
    BigDecimal sumAmountByCommunity(@Param("communityId") Long communityId);

    @Query("select coalesce(sum(e.amount), 0) from Expense e "
            + "where e.community.id = :communityId and e.status = :status")
    BigDecimal sumAmountByCommunityAndStatus(@Param("communityId") Long communityId,
                                             @Param("status") String status);

    @Query("select coalesce(sum(e.amount), 0) from Expense e " +
            "where e.community.id = :communityId and e.status = 'APPROVED' " +
            "and e.createdAt between :from and :to")
    BigDecimal sumApprovedAmountByCommunityAndCreatedAtBetween(@Param("communityId") Long communityId,
                                                                @Param("from") LocalDateTime from,
                                                                @Param("to") LocalDateTime to);

    @Query("""
            SELECT SUM(CASE WHEN e.status = 'PENDING' THEN 1 ELSE 0 END),
                   COALESCE(SUM(e.amount), 0),
                   COALESCE(SUM(CASE WHEN e.status = 'PENDING' THEN e.amount ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN e.status = 'APPROVED' AND e.createdAt BETWEEN :from AND :to
                                     THEN e.amount ELSE 0 END), 0)
            FROM Expense e WHERE e.community.id = :communityId
            """)
    Object[] getDashboardSummary(@Param("communityId") Long communityId,
                                 @Param("from") LocalDateTime from,
                                 @Param("to") LocalDateTime to);
}
