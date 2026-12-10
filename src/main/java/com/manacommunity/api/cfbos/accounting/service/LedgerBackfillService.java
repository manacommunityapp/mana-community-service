package com.manacommunity.api.cfbos.accounting.service;

import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Idempotently migrates historical rows from {@code general_ledger_entry}
 * into the canonical CFBOS {@code cfbos_journal_entry} / {@code cfbos_journal_line} ledger.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerBackfillService {

    private final GeneralLedgerEntryRepository legacyGlRepo;
    private final AccountingEngine accountingEngine;
    private final CfbosChartOfAccountsInitializer initializer;

    @Autowired(required = false)
    private JournalEntryRepository journalEntryRepository;

    public record BackfillResult(Long communityId, int groupsScanned, int posted, int skipped) {}

    @Transactional
    public BackfillResult backfillCommunityLegacyEntries(Long communityId) {
        if (communityId == null) {
            throw new IllegalArgumentException("communityId is required");
        }
        initializer.ensureInitialized(communityId);

        List<GeneralLedgerEntry> rows = legacyGlRepo.findByCommunityIdOrderByEntryDateDesc(communityId);
        Map<String, List<GeneralLedgerEntry>> grouped = new LinkedHashMap<>();
        for (GeneralLedgerEntry row : rows) {
            String refType = row.getReferenceType() != null ? row.getReferenceType() : "GENERAL";
            String refId = row.getReferenceId() != null ? row.getReferenceId() : String.valueOf(row.getId());
            grouped.computeIfAbsent(refType + "::" + refId, k -> new ArrayList<>()).add(row);
        }

        int posted = 0;
        int skipped = 0;
        for (Map.Entry<String, List<GeneralLedgerEntry>> entry : grouped.entrySet()) {
            List<GeneralLedgerEntry> group = entry.getValue();
            BigDecimal debits = group.stream()
                    .map(r -> r.getDebit() != null ? r.getDebit() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal credits = group.stream()
                    .map(r -> r.getCredit() != null ? r.getCredit() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (debits.signum() <= 0 || debits.compareTo(credits) != 0) {
                skipped++;
                continue;
            }

            GeneralLedgerEntry first = group.get(0);
            String refType = first.getReferenceType() != null ? first.getReferenceType() : "GENERAL";
            String refId = first.getReferenceId() != null ? first.getReferenceId() : String.valueOf(first.getId());
            String docType = ("LEGACY_GL_" + refType);
            if (docType.length() > 50) {
                docType = docType.substring(0, 50);
            }
            long docId = deterministicPositiveId(entry.getKey());
            SourceModule module = mapLegacyModule(refType);

            if (isAlreadyRepresentedInCanonicalLedger(module, docType, docId, refType, refId)) {
                skipped++;
                continue;
            }

            List<JournalEntryRequest.LineRequest> lines = group.stream()
                    .map(r -> JournalEntryRequest.LineRequest.builder()
                            .accountCode(mapLegacyAccountCode(r.getAccountCode()))
                            .debitAmount(r.getDebit() != null ? r.getDebit() : BigDecimal.ZERO)
                            .creditAmount(r.getCredit() != null ? r.getCredit() : BigDecimal.ZERO)
                            .narration(r.getDescription())
                            .build())
                    .toList();

            LocalDate entryDate = first.getEntryDate() != null ? first.getEntryDate() : LocalDate.now();
            String narration = first.getDescription() != null && !first.getDescription().isBlank()
                    ? first.getDescription()
                    : "Legacy GL backfill: " + entry.getKey();

            try {
                accountingEngine.createAndPostJournalEntry(JournalEntryRequest.builder()
                        .communityId(communityId)
                        .entryDate(entryDate)
                        .narration(narration)
                        .sourceModule(module)
                        .sourceDocumentType(docType)
                        .sourceDocumentId(docId)
                        .lines(lines)
                        .build());
                posted++;
            } catch (Exception ex) {
                log.warn("[LEDGER-BACKFILL] Skipping legacy group {} for community={}: {}",
                        entry.getKey(), communityId, ex.getMessage());
                skipped++;
            }
        }

        log.info("[LEDGER-BACKFILL] community={} scanned={} posted={} skipped={}",
                communityId, grouped.size(), posted, skipped);
        return new BackfillResult(communityId, grouped.size(), posted, skipped);
    }

    static SourceModule mapLegacyModule(String refType) {
        if (refType == null) return SourceModule.BILLING;
        String upper = refType.toUpperCase();
        if (upper.contains("PROC")) return SourceModule.VENDOR;
        if (upper.contains("PAY") || upper.contains("CHEQUE")) return SourceModule.PAYMENT;
        return SourceModule.BILLING;
    }

    static String mapLegacyAccountCode(String legacyCode) {
        if (legacyCode == null) return "4001";
        return switch (legacyCode) {
            case "1010", "1000" -> "1110";
            case "1100" -> "1200";
            case "2030", "2150" -> "2000";
            case "3010", "3100" -> "4100";
            default -> legacyCode;
        };
    }

    /**
     * Prevents duplicate CFBOS postings for {@code general_ledger_entry} groups that were already
     * dual-written into {@code cfbos_journal_entry} with a canonical source document reference.
     */
    public boolean isAlreadyRepresentedInCanonicalLedger(
            SourceModule legacyModule,
            String legacyDocType,
            long legacyDocId,
            String refType,
            String refId) {
        if (journalEntryRepository == null) {
            return false;
        }
        if (journalEntryRepository
                .findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(legacyModule, legacyDocType, legacyDocId)
                .isPresent()) {
            return true;
        }
        Long parsedId = parseTrailingId(refId);
        if (parsedId == null) {
            return false;
        }
        String upperRef = refType != null ? refType.toUpperCase() : "";
        return switch (upperRef) {
            case "INVOICE" -> hasAnyCanonicalEntry(parsedId,
                    new SourceDoc(SourceModule.BILLING, "FINANCE_INVOICE_ISSUED"),
                    new SourceDoc(SourceModule.BILLING, "MAINTENANCE_INVOICE_ISSUED"),
                    new SourceDoc(SourceModule.MAINTENANCE, "MAINTENANCE_MANUAL_RECEIPT"),
                    new SourceDoc(SourceModule.MAINTENANCE, "WEBHOOK_INV"));
            case "PAYMENT", "INVOICE_PAYMENT" -> hasAnyCanonicalEntry(parsedId,
                    new SourceDoc(SourceModule.BILLING, "FINANCE_INVOICE_PAID"),
                    new SourceDoc(SourceModule.MAINTENANCE, "FINANCE_INVOICE_PAID"),
                    new SourceDoc(SourceModule.BILLING, "WEBHOOK_CFBOS_INV"),
                    new SourceDoc(SourceModule.MAINTENANCE, "WEBHOOK_INV"),
                    new SourceDoc(SourceModule.MAINTENANCE, "MAINTENANCE_MANUAL_RECEIPT"));
            case "CHEQUE_CLEAR" -> hasAnyCanonicalEntry(parsedId,
                    new SourceDoc(SourceModule.MAINTENANCE, "CHEQUE_CLEAR"));
            case "CHEQUE_BOUNCE" -> hasAnyCanonicalEntry(parsedId,
                    new SourceDoc(SourceModule.MAINTENANCE, "CHEQUE_BOUNCE"));
            case "CHEQUE_BOUNCE_FEE" -> hasAnyCanonicalEntry(parsedId,
                    new SourceDoc(SourceModule.MAINTENANCE, "CHEQUE_BOUNCE_FEE"));
            case "CREDIT_NOTE" -> hasAnyCanonicalEntry(parsedId,
                    new SourceDoc(SourceModule.BILLING, "CREDIT_NOTE"));
            case "VENDOR_BILL" -> hasAnyCanonicalEntry(parsedId,
                    new SourceDoc(SourceModule.VENDOR, "SOCIETY_VENDOR_BILL_PAID"));
            default -> false;
        };
    }

    private record SourceDoc(SourceModule module, String docType) {}

    private boolean hasAnyCanonicalEntry(Long docId, SourceDoc... candidates) {
        for (SourceDoc c : candidates) {
            if (journalEntryRepository
                    .findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(c.module(), c.docType(), docId)
                    .isPresent()) {
                return true;
            }
        }
        return false;
    }

    public static Long parseTrailingId(String refId) {
        if (refId == null || refId.isBlank()) {
            return null;
        }
        String trimmed = refId.trim();
        try {
            return Long.parseLong(trimmed);
        } catch (NumberFormatException ignored) {
            int dash = trimmed.lastIndexOf('-');
            if (dash >= 0 && dash < trimmed.length() - 1) {
                try {
                    return Long.parseLong(trimmed.substring(dash + 1));
                } catch (NumberFormatException ignored2) {
                    return null;
                }
            }
            return null;
        }
    }

    public static long deterministicPositiveId(String key) {
        long h = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        return h == Long.MIN_VALUE ? 1L : Math.abs(h);
    }
}
