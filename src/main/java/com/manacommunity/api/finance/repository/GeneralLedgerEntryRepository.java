package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface GeneralLedgerEntryRepository extends JpaRepository<GeneralLedgerEntry, Long> {

    @Query("SELECT e FROM GeneralLedgerEntry e WHERE e.communityId=:communityId AND e.fundOwnerType='COMMUNITY' AND e.fundOwnerId=:communityId ORDER BY e.entryDate DESC")
    List<GeneralLedgerEntry> findByCommunityIdOrderByEntryDateDesc(Long communityId);

    /**
     * Idempotency guard for {@code GeneralLedgerEntryService.postDoubleEntry}: a source
     * document must never be posted to the ledger twice (an invoice toggled
     * Paid -> Pending -> Paid used to produce two DR Cash / CR AR pairs).
     * Backed by the index created in V504.
     */
    boolean existsByCommunityIdAndReferenceTypeAndReferenceId(Long communityId,
                                                              String referenceType,
                                                              String referenceId);

    boolean existsByCommunityIdAndFundOwnerTypeAndFundOwnerIdAndReferenceTypeAndReferenceId(
            Long communityId, String fundOwnerType, Long fundOwnerId, String referenceType, String referenceId);

    @Query("SELECT COALESCE(SUM(e.credit), 0) FROM GeneralLedgerEntry e " +
            "WHERE e.communityId = :communityId AND e.fundOwnerType = 'COMMUNITY' AND e.fundOwnerId = :communityId AND e.accountCode LIKE '3%' " +
            "AND e.entryDate BETWEEN :from AND :to")
    BigDecimal sumIncomeCredits(Long communityId, LocalDate from, LocalDate to);

    @Query("SELECT COALESCE(SUM(e.debit), 0) FROM GeneralLedgerEntry e " +
            "WHERE e.communityId = :communityId AND e.fundOwnerType = 'COMMUNITY' AND e.fundOwnerId = :communityId AND e.accountCode LIKE '4%' " +
            "AND e.entryDate BETWEEN :from AND :to")
    BigDecimal sumExpenseDebits(Long communityId, LocalDate from, LocalDate to);

    @Query("SELECT COALESCE(SUM(e.credit), 0) FROM GeneralLedgerEntry e " +
            "WHERE e.communityId = :communityId AND e.fundOwnerType = 'COMMUNITY' AND e.fundOwnerId = :communityId AND e.accountCode LIKE '3%' " +
            "AND e.entryDate BETWEEN :from AND :to")
    BigDecimal sumMonthlyCollections(Long communityId, LocalDate from, LocalDate to);
}
