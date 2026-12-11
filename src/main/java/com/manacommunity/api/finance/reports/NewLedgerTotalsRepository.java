package com.manacommunity.api.finance.reports;

import com.manacommunity.api.cfbos.accounting.entity.JournalLine;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * Totals from the newer (CFBOS) ledger. An entry belongs to a society through its fiscal year or, where the
 * year is shared by everyone, through the account it was booked to.
 */
public interface NewLedgerTotalsRepository extends Repository<JournalLine, Long> {

    /** Rows of (account code, account name, account type, debits, credits, number of lines). */
    @Query("SELECT a.code, a.name, a.accountType, SUM(l.debitAmount), SUM(l.creditAmount), COUNT(l) "
            + "FROM JournalLine l JOIN l.account a JOIN l.journalEntry e JOIN e.fiscalYear f "
            + "WHERE (f.communityId = :communityId OR (f.communityId IS NULL AND a.communityId = :communityId)) "
            + "AND e.entryDate BETWEEN :from AND :to "
            + "AND e.status <> com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus.DRAFT "
            + "GROUP BY a.code, a.name, a.accountType")
    List<Object[]> totalsByAccount(@Param("communityId") Long communityId,
                                   @Param("from") LocalDate from,
                                   @Param("to") LocalDate to);

    /** Lines that name no society at all, so they can appear in nobody's statements. */
    @Query("SELECT COUNT(l) FROM JournalLine l JOIN l.account a JOIN l.journalEntry e JOIN e.fiscalYear f "
            + "WHERE f.communityId IS NULL AND a.communityId IS NULL AND e.entryDate BETWEEN :from AND :to "
            + "AND e.status <> com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus.DRAFT")
    long linesWithNoSociety(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
