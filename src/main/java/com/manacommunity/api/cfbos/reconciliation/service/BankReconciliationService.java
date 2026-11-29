package com.manacommunity.api.cfbos.reconciliation.service;

import com.manacommunity.api.cfbos.reconciliation.entity.BankReconciliation;
import com.manacommunity.api.cfbos.reconciliation.entity.BankReconciliationLine;
import com.manacommunity.api.cfbos.reconciliation.repository.BankReconciliationLineRepository;
import com.manacommunity.api.cfbos.reconciliation.repository.BankReconciliationRepository;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BankReconciliationService {

    private final BankReconciliationRepository reconciliationRepository;
    private final BankReconciliationLineRepository lineRepository;

    /** Opens a new reconciliation for the given bank account + period. */
    @Transactional
    public BankReconciliation openReconciliation(Long bankAccountId, Long communityId,
                                                  LocalDate periodStart, LocalDate periodEnd,
                                                  BigDecimal openingBalance,
                                                  BigDecimal closingBalancePerBank,
                                                  Long createdBy) {
        reconciliationRepository
                .findByBankAccountIdAndPeriodStartAndPeriodEnd(bankAccountId, periodStart, periodEnd)
                .ifPresent(r -> { throw new CfbosException(
                        "A reconciliation already exists for account " + bankAccountId
                        + " for period " + periodStart + " – " + periodEnd); });

        BankReconciliation rec = BankReconciliation.builder()
                .bankAccountId(bankAccountId)
                .communityId(communityId)
                .periodStart(periodStart)
                .periodEnd(periodEnd)
                .openingBalance(openingBalance)
                .closingBalancePerBank(closingBalancePerBank)
                .status(BankReconciliation.ReconciliationStatus.IN_PROGRESS)
                .createdBy(createdBy)
                .build();
        return reconciliationRepository.save(rec);
    }

    /** Adds a bank statement line to the reconciliation. */
    @Transactional
    public BankReconciliationLine addLine(Long reconciliationId, String transactionRef,
                                          LocalDate transactionDate, BigDecimal amount,
                                          String description) {
        BankReconciliation rec = getOrThrow(reconciliationId);
        guardEditable(rec);

        BankReconciliationLine line = BankReconciliationLine.builder()
                .reconciliation(rec)
                .transactionRef(transactionRef)
                .transactionDate(transactionDate)
                .amount(amount)
                .description(description)
                .status(BankReconciliationLine.LineStatus.UNMATCHED)
                .build();
        return lineRepository.save(line);
    }

    /** Marks a line as matched against a journal entry. */
    @Transactional
    public BankReconciliationLine matchLine(Long lineId, Long journalEntryId) {
        BankReconciliationLine line = lineRepository.findById(lineId)
                .orElseThrow(() -> new CfbosResourceNotFoundException("BankReconciliationLine", lineId));
        guardEditable(line.getReconciliation());

        line.setMatchedJournalEntryId(journalEntryId);
        line.setStatus(BankReconciliationLine.LineStatus.MATCHED);
        return lineRepository.save(line);
    }

    /** Flags a line as an exception with an explanatory note. */
    @Transactional
    public BankReconciliationLine flagException(Long lineId, String note) {
        BankReconciliationLine line = lineRepository.findById(lineId)
                .orElseThrow(() -> new CfbosResourceNotFoundException("BankReconciliationLine", lineId));
        guardEditable(line.getReconciliation());

        line.setStatus(BankReconciliationLine.LineStatus.EXCEPTION);
        line.setExceptionNote(note);
        return lineRepository.save(line);
    }

    /**
     * Closes a reconciliation: computes the closing balance per books from matched
     * journal lines, calculates the unreconciled difference, and sets status COMPLETED.
     * Requires that no UNMATCHED lines remain (exceptions are allowed).
     */
    @Transactional
    public BankReconciliation complete(Long reconciliationId, BigDecimal closingBalancePerBooks,
                                       Long completedBy) {
        BankReconciliation rec = getOrThrow(reconciliationId);
        guardEditable(rec);

        long unmatched = lineRepository.countUnmatchedByReconciliationId(reconciliationId);
        if (unmatched > 0) {
            throw new CfbosException(
                    "Cannot complete reconciliation: " + unmatched + " line(s) are still UNMATCHED.");
        }

        rec.setClosingBalancePerBooks(closingBalancePerBooks);
        rec.setUnreconciledDifference(
                rec.getClosingBalancePerBank().subtract(closingBalancePerBooks));
        rec.setStatus(BankReconciliation.ReconciliationStatus.COMPLETED);
        rec.setCompletedBy(completedBy);
        rec.setCompletedAt(LocalDateTime.now());
        return reconciliationRepository.save(rec);
    }

    public List<BankReconciliation> listForCommunity(Long communityId) {
        return reconciliationRepository.findByCommunityIdOrderByPeriodEndDesc(communityId);
    }

    public List<BankReconciliationLine> linesFor(Long reconciliationId) {
        return lineRepository.findByReconciliationId(reconciliationId);
    }

    // ---- helpers ----

    private BankReconciliation getOrThrow(Long id) {
        return reconciliationRepository.findById(id)
                .orElseThrow(() -> new CfbosResourceNotFoundException("BankReconciliation", id));
    }

    private void guardEditable(BankReconciliation rec) {
        if (rec.getStatus() == BankReconciliation.ReconciliationStatus.COMPLETED) {
            throw new CfbosException(
                    "Reconciliation " + rec.getId() + " is COMPLETED and cannot be modified.");
        }
    }
}
