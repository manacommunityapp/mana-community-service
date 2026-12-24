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
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class BankStatementReconciliationService {

    /** A flat pays the same amount every month, so flat and amount only identify a payment near its own date. */
    private static final int FLAT_MATCH_DAYS = 7;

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
        return importNew(parsed, community);
    }

    /** Reads a bank's CSV by the columns the office chose; lines already imported before are skipped. */
    public BankStatementUploadResponse processCsv(String content, com.manacommunity.api.cfbos.treasury.parser.CsvBankStatementParser.Mapping mapping,
                                                  Community community) {
        return importNew(csvParser.parse(content, mapping, community), community);
    }

    /**
     * Imports the lines not imported before. Lines are counted, not just looked up: two residents can pay
     * the same amount on the same day with nothing to tell the lines apart, and both are real money.
     */
    private BankStatementUploadResponse importNew(List<BankStatementTransaction> parsed, Community community) {
        List<BankStatementTransaction> earlier = community != null && community.getId() != null
                ? transactionRepository.findByCommunityId(community.getId()) : List.of();
        Map<String, Integer> imported = new HashMap<>();
        for (BankStatementTransaction old : earlier) imported.merge(fingerprint(old), 1, Integer::sum);
        List<BankStatementTransaction> fresh = new ArrayList<>();
        for (BankStatementTransaction tx : parsed) {
            String key = fingerprint(tx);
            int left = imported.getOrDefault(key, 0);
            if (left > 0) imported.put(key, left - 1);
            else fresh.add(tx);
        }
        BankStatementUploadResponse response = reconcile(fresh, community, earlier);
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

    /** Matches a credit only when exactly one unused cheque or paid invoice fits; anything else is left for a person. */
    private BankStatementUploadResponse reconcile(List<BankStatementTransaction> parsed, Community community,
                                                  List<BankStatementTransaction> earlier) {
        Set<Long> usedInvoices = new HashSet<>();
        Set<Long> usedCheques = new HashSet<>();
        for (BankStatementTransaction old : earlier) {
            if (old.getStatus() != ReconciliationStatus.MATCHED_AUTO && old.getStatus() != ReconciliationStatus.MATCHED_MANUAL) continue;
            if (old.getMatchedInvoiceId() != null) usedInvoices.add(old.getMatchedInvoiceId());
            if (old.getMatchedPaymentId() != null) usedCheques.add(old.getMatchedPaymentId());
        }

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

            if ("CR".equalsIgnoreCase(tx.getEntryType()) && tx.getAmount() != null && tx.getAmount().signum() > 0) {
                List<ChequePaymentRecord> cheques = communityCheques.stream()
                        .filter(c -> !usedCheques.contains(c.getId()))
                        .filter(c -> c.getAmount() != null && c.getAmount().compareTo(tx.getAmount()) == 0)
                        .filter(c -> tx.getReferenceNumber() != null && c.getChequeNumber() != null
                                && !c.getChequeNumber().isBlank() && tx.getReferenceNumber().contains(c.getChequeNumber()))
                        .toList();
                if (cheques.size() == 1) {
                    ChequePaymentRecord cheque = cheques.get(0);
                    usedCheques.add(cheque.getId());
                    if (cheque.getInvoiceId() != null) usedInvoices.add(cheque.getInvoiceId());
                    tx.setMatchedPaymentId(cheque.getId());
                    tx.setMatchedInvoiceId(cheque.getInvoiceId());
                    tx.setStatus(ReconciliationStatus.MATCHED_AUTO);
                    tx.setConfidenceScore(0.98);
                    autoMatched++;
                    continue;
                }

                List<Invoice> sameAmount = cheques.isEmpty() ? communityInvoices.stream()
                        .filter(inv -> !usedInvoices.contains(inv.getId()))
                        .filter(inv -> inv.getTotalAmount() != null && inv.getTotalAmount().compareTo(tx.getAmount()) == 0)
                        .toList() : List.of();
                List<Invoice> invoices = sameAmount.stream()
                        .filter(inv -> tx.getReferenceNumber() != null && inv.getInvoiceNumber() != null
                                && !inv.getInvoiceNumber().isBlank() && tx.getReferenceNumber().contains(inv.getInvoiceNumber()))
                        .toList();
                if (invoices.isEmpty()) {
                    invoices = sameAmount.stream()
                            .filter(inv -> tx.getDetectedFlatNumber() != null && inv.getResident() != null
                                    && tx.getDetectedFlatNumber().equalsIgnoreCase(inv.getResident().getFlatNo()))
                            .filter(inv -> inv.getPaidAt() != null && near(inv.getPaidAt().toLocalDate(), tx.getTransactionDate()))
                            .toList();
                }
                if (invoices.size() == 1) {
                    usedInvoices.add(invoices.get(0).getId());
                    tx.setMatchedInvoiceId(invoices.get(0).getId());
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

    private static boolean near(LocalDate paid, LocalDate credited) {
        return credited != null && Math.abs(ChronoUnit.DAYS.between(paid, credited)) <= FLAT_MATCH_DAYS;
    }

    public List<BankStatementTransaction> getUnmatchedTransactions(Long communityId) {
        return transactionRepository.findByCommunityIdAndStatus(communityId, ReconciliationStatus.UNMATCHED);
    }
}
