package com.manacommunity.api.cfbos.accounting.repository;

import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {
    Page<JournalEntry> findByStatusAndEntryDateBetween(JournalEntryStatus status,
                                                        LocalDate from, LocalDate to,
                                                        Pageable pageable);
    Page<JournalEntry> findByFiscalYearCommunityIdAndEntryDateBetween(Long communityId, LocalDate from, LocalDate to,
                                                                       Pageable pageable);
    Optional<JournalEntry> findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(
            SourceModule sourceModule, String sourceDocumentType, Long sourceDocumentId);

    List<JournalEntry> findByFiscalYearCommunityIdOrderByEntryDateDesc(Long communityId);

    long countByFiscalYearCommunityIdAndStatus(Long communityId, JournalEntryStatus status);

    /** Income less what was taken back, so a reversed entry adds up to nothing. */
    @Query("SELECT je.sourceModule, COALESCE(SUM(jl.creditAmount - jl.debitAmount), 0) " +
           "FROM JournalLine jl JOIN jl.journalEntry je " +
           "WHERE je.fiscalYear.communityId = :communityId " +
           "AND je.status <> com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus.DRAFT " +
           "AND jl.account.accountType = com.manacommunity.api.cfbos.accounting.enums.AccountType.INCOME " +
           "GROUP BY je.sourceModule")
    List<Object[]> sumPostedIncomeCreditsByCommunityGroupedByModule(@Param("communityId") Long communityId);

    @Query("SELECT je.sourceModule, COALESCE(SUM(jl.debitAmount - jl.creditAmount), 0) " +
           "FROM JournalLine jl JOIN jl.journalEntry je " +
           "WHERE je.fiscalYear.communityId = :communityId " +
           "AND je.status <> com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus.DRAFT " +
           "AND jl.account.accountType = com.manacommunity.api.cfbos.accounting.enums.AccountType.EXPENSE " +
           "GROUP BY je.sourceModule")
    List<Object[]> sumPostedExpenseDebitsByCommunityGroupedByModule(@Param("communityId") Long communityId);
}
