package com.manacommunity.api.repository;

import com.manacommunity.api.model.Invoice;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"resident", "expense"})
    Page<Invoice> findByCommunityIdOrderByGeneratedAtDesc(Long communityId, Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"resident", "expense"})
    Page<Invoice> findByCommunityIdAndStatusOrderByGeneratedAtDesc(
            Long communityId, String status, Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"resident", "expense"})
    List<Invoice> findByResidentIdOrderByGeneratedAtDesc(Long residentId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"resident", "expense"})
    Page<Invoice> findByResidentIdOrderByGeneratedAtDesc(Long residentId, Pageable pageable);

    List<Invoice> findByExpenseId(Long expenseId);

    /** Serialises concurrent payments against one invoice. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM Invoice i WHERE i.id = :id")
    java.util.Optional<Invoice> lockForSettlement(@Param("id") Long id);

    long countByCommunityIdAndStatus(Long communityId, String status);

    long countByResidentIdAndStatus(Long residentId, String status);

    @Query("SELECT i FROM Invoice i WHERE i.community.id = :communityId AND i.resident.id = :residentId "
            + "AND UPPER(i.status) NOT IN ('PAID', 'CANCELLED')")
    List<Invoice> findUnpaidByResident(@Param("communityId") Long communityId, @Param("residentId") Long residentId);

    java.util.Optional<Invoice> findByIdAndCommunityId(Long id, Long communityId);

    List<Invoice> findByCommunityId(Long communityId);

    List<Invoice> findByCommunityIdAndStatusInAndDueDateLessThanEqual(Long communityId, java.util.Collection<String> statuses, java.time.LocalDate date);

    long countByCommunityId(Long communityId);

    @Query("SELECT COUNT(i) FROM Invoice i WHERE i.community.id = :cid " +
           "AND i.status IN ('UNPAID','OVERDUE','PARTIAL') AND i.dueDate < :today")
    long countOverdue(@Param("cid") Long communityId, @Param("today") LocalDate today);

    @Query("SELECT COALESCE(SUM(i.totalAmount), 0) FROM Invoice i WHERE i.community.id = :cid " +
           "AND i.status IN ('UNPAID','OVERDUE') AND i.dueDate < :today")
    java.math.BigDecimal sumOverdueAmount(@Param("cid") Long communityId, @Param("today") LocalDate today);

    @Query("""
            SELECT COALESCE(SUM(CASE WHEN i.status = 'PARTIAL' THEN
                GREATEST(i.totalAmount - COALESCE((
                    SELECT SUM(p.amount - p.refundedAmount) FROM PaymentOrder p
                    WHERE p.communityId = :cid AND p.referenceId = i.id
                      AND p.referenceType = com.manacommunity.api.payments.model.PaymentReferenceType.MAINTENANCE_BILL
                      AND p.status IN (com.manacommunity.api.payments.model.PaymentOrderStatus.SUCCESS,
                                       com.manacommunity.api.payments.model.PaymentOrderStatus.PARTIALLY_REFUNDED)
                ), 0), 0)
                ELSE i.totalAmount END), 0)
            FROM Invoice i
            WHERE i.community.id = :cid AND i.status IN ('UNPAID','OVERDUE','PARTIAL')
            """)
    java.math.BigDecimal sumOutstandingAmount(@Param("cid") Long communityId);

    @Query("SELECT COUNT(i) FROM Invoice i WHERE i.community.id = :cid " +
           "AND i.status IN ('UNPAID','OVERDUE','PARTIAL')")
    long countOutstanding(@Param("cid") Long communityId);

    @Query("SELECT COALESCE(SUM(i.totalAmount), 0) FROM Invoice i WHERE i.community.id = :cid " +
           "AND i.expense IS NULL AND i.status = 'PAID' AND i.paidAt BETWEEN :from AND :to")
    java.math.BigDecimal sumCollectedBetween(@Param("cid") Long communityId,
                                              @Param("from") LocalDateTime from,
                                              @Param("to") LocalDateTime to);

    java.util.List<Invoice> findByCommunityIdAndGeneratedAtBetween(
            Long communityId,
            java.time.LocalDateTime from,
            java.time.LocalDateTime to);
}
