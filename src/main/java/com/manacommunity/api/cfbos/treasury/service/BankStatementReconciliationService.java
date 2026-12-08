package com.manacommunity.api.cfbos.treasury.service;

import com.manacommunity.api.cfbos.treasury.dto.BankStatementUploadResponse;
import com.manacommunity.api.cfbos.treasury.entity.BankStatementTransaction;
import com.manacommunity.api.cfbos.treasury.enums.ReconciliationStatus;
import com.manacommunity.api.cfbos.treasury.parser.Camt053BankStatementParser;
import com.manacommunity.api.cfbos.treasury.parser.Mt940BankStatementParser;
import com.manacommunity.api.cfbos.treasury.repository.BankStatementTransactionRepository;
import com.manacommunity.api.finance.entity.ChequePaymentRecord;
import com.manacommunity.api.finance.repository.ChequePaymentRecordRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class BankStatementReconciliationService {

    private final Mt940BankStatementParser mt940Parser;
    private final Camt053BankStatementParser camt053Parser;
    private final BankStatementTransactionRepository transactionRepository;

    @Autowired
    private com.manacommunity.api.cfbos.treasury.parser.CsvBankStatementParser csvParser = new com.manacommunity.api.cfbos.treasury.parser.CsvBankStatementParser();

    @Autowired(required = false)
    private InvoiceRepository invoiceRepository;

    @Autowired(required = false)
    private ChequePaymentRecordRepository chequeRepository;

    @Transactional
    public BankStatementUploadResponse processStatement(String content, String filename, Community community) {
        List<BankStatementTransaction> parsed;
        if (filename.toLowerCase().endsWith(".xml")) {
            parsed = camt053Parser.parse(content, community);
        } else {
            parsed = mt940Parser.parse(content, community);
        }
        return reconcile(parsed, community);
    }

    /** Reads a bank's CSV by the columns the office chose; lines already imported before are skipped. */
    public BankStatementUploadResponse processCsv(String content, com.manacommunity.api.cfbos.treasury.parser.CsvBankStatementParser.Mapping mapping,
                                                  Community community) {
        List<BankStatementTransaction> parsed = csvParser.parse(content, mapping, community);
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (community != null && community.getId() != null) {
            for (BankStatementTransaction old : transactionRepository.findByCommunityId(community.getId())) {
                seen.add(fingerprint(old));
            }
        }
        List<BankStatementTransaction> fresh = new java.util.ArrayList<>();
        for (BankStatementTransaction tx : parsed) {
            if (seen.add(fingerprint(tx))) fresh.add(tx);
        }
        BankStatementUploadResponse response = reconcile(fresh, community);
        int skipped = parsed.size() - fresh.size();
        if (skipped > 0) {
            response.getParsingNotes().add(skipped + " lines were already imported earlier and were skipped.");
        }
        return response;
    }

    private static String fingerprint(BankStatementTransaction tx) {
        return tx.getTransactionDate() + "|" + tx.getEntryType() + "|" + (tx.getAmount() == null ? "" : tx.getAmount().stripTrailingZeros().toPlainString())
                + "|" + (tx.getReferenceNumber() == null ? "" : tx.getReferenceNumber().trim().toUpperCase())
                + "|" + (tx.getNarration() == null ? "" : tx.getNarration().trim().toUpperCase());
    }

    private BankStatementUploadResponse reconcile(List<BankStatementTransaction> parsed, Community community) {
        List<Invoice> communityInvoices = (invoiceRepository != null && community != null && community.getId() != null)
                ? invoiceRepository.findByCommunityIdAndStatusOrderByGeneratedAtDesc(
                        community.getId(), "PAID", PageRequest.of(0, 1000)).getContent()
                : List.of();
        List<ChequePaymentRecord> communityCheques = (chequeRepository != null && community != null && community.getId() != null)
                ? chequeRepository.findByCommunityIdAndStatusOrderByCreatedAtDesc(community.getId(), "CLEARED")
                : List.of();

        BigDecimal totalCr = BigDecimal.ZERO;
        BigDecimal totalDr = BigDecimal.ZERO;
        int autoMatched = 0;

        for (BankStatementTransaction tx : parsed) {
            if ("CR".equalsIgnoreCase(tx.getEntryType())) {
                totalCr = totalCr.add(tx.getAmount());
            } else {
                totalDr = totalDr.add(tx.getAmount());
            }

            if ("CR".equalsIgnoreCase(tx.getEntryType()) && tx.getAmount() != null) {
                Optional<ChequePaymentRecord> chequeMatch = communityCheques.stream()
                        .filter(c -> c.getAmount() != null && c.getAmount().compareTo(tx.getAmount()) == 0)
                        .filter(c -> tx.getReferenceNumber() != null && c.getChequeNumber() != null
                                && tx.getReferenceNumber().contains(c.getChequeNumber()))
                        .findFirst();
                if (chequeMatch.isPresent()) {
                    tx.setMatchedPaymentId(chequeMatch.get().getId());
                    tx.setMatchedInvoiceId(chequeMatch.get().getInvoiceId());
                    tx.setStatus(ReconciliationStatus.MATCHED_AUTO);
                    tx.setConfidenceScore(0.98);
                    autoMatched++;
                    continue;
                }

                Optional<Invoice> invoiceMatch = communityInvoices.stream()
                        .filter(inv -> inv.getTotalAmount() != null && inv.getTotalAmount().compareTo(tx.getAmount()) == 0)
                        .filter(inv -> (tx.getDetectedFlatNumber() != null && inv.getResident() != null
                                && tx.getDetectedFlatNumber().equalsIgnoreCase(inv.getResident().getFlatNo()))
                                || (tx.getReferenceNumber() != null && inv.getInvoiceNumber() != null
                                && tx.getReferenceNumber().contains(inv.getInvoiceNumber())))
                        .findFirst();
                if (invoiceMatch.isPresent()) {
                    tx.setMatchedInvoiceId(invoiceMatch.get().getId());
                    tx.setStatus(ReconciliationStatus.MATCHED_AUTO);
                    tx.setConfidenceScore(0.95);
                    autoMatched++;
                    continue;
                }
            }
            tx.setStatus(ReconciliationStatus.UNMATCHED);
        }

        transactionRepository.saveAll(parsed);

        List<String> notes = new ArrayList<>();
        notes.add("Successfully parsed " + parsed.size() + " statement lines.");
        if (autoMatched > 0) {
            notes.add("Auto-matched " + autoMatched + " transactions via flat/UTR heuristics.");
        }

        return BankStatementUploadResponse.builder()
                .totalParsed(parsed.size())
                .autoMatchedCount(autoMatched)
                .unmatchedCount(parsed.size() - autoMatched)
                .totalCreditAmount(totalCr)
                .totalDebitAmount(totalDr)
                .parsingNotes(notes)
                .build();
    }

    public List<BankStatementTransaction> getUnmatchedTransactions(Long communityId) {
        return transactionRepository.findByCommunityIdAndStatus(communityId, ReconciliationStatus.UNMATCHED);
    }
}
