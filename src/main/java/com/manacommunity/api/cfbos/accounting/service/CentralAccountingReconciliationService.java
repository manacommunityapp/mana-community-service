package com.manacommunity.api.cfbos.accounting.service;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PaymentChannel;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.entity.JournalLine;
import com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.commerce.core.model.CommerceSettlement;
import com.manacommunity.api.commerce.core.repository.CommerceSettlementRepository;
import com.manacommunity.api.events.entity.EventExpense;
import com.manacommunity.api.events.entity.EventInvoice;
import com.manacommunity.api.events.repository.EventExpenseRepository;
import com.manacommunity.api.events.repository.EventInvoiceRepository;
import com.manacommunity.api.finance.entity.FinanceInvoice;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.repository.FinanceInvoiceRepository;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.manacommunity.api.fresh.dispatch.model.FreshVendorSettlement;
import com.manacommunity.api.fresh.dispatch.model.SettlementStatus;
import com.manacommunity.api.fresh.dispatch.repository.FreshVendorSettlementRepository;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.entity.MarketplaceSettlementRecord;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.marketplace.repository.MarketplaceSettlementRepository;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.model.LedgerEntry;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.repository.LedgerEntryRepository;
import com.manacommunity.api.socialcircle.entity.KittyPartyContribution;
import com.manacommunity.api.socialcircle.entity.KittyPartyCycle;
import com.manacommunity.api.socialcircle.entity.KittyPartyRotation;
import com.manacommunity.api.socialcircle.repository.KittyPartyContributionRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyRotationRepository;
import com.manacommunity.api.sports.model.SportsTournamentPlayerPayment;
import com.manacommunity.api.sports.model.TrainerSlotBooking;
import com.manacommunity.api.sports.repository.SportsTournamentPlayerPaymentRepository;
import com.manacommunity.api.sports.repository.TrainerSlotBookingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * Reconciles every legacy ledger, module sub-ledger, invoice table, and payment table
 * against the single authoritative CFBOS {@code cfbos_journal_entry} general ledger.
 *
 * <p>Covers:
 * <ul>
 *   <li>Maintenance {@code general_ledger_entry} &amp; legacy {@code ledger_entry}</li>
 *   <li>Legacy maintenance {@code invoice}, {@code finance_invoice}, and {@code payment_order}</li>
 *   <li>Event invoices, expenses, and Sports tournament/trainer collections</li>
 *   <li>Mana Fresh vendor settlements &amp; Marketplace / Commerce commission settlements</li>
 *   <li>Social Circle Kitty Party member contributions &amp; rotation payouts</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CentralAccountingReconciliationService {

    private static final int MAX_SAMPLE_ISSUES = 10;

    private final JournalEntryRepository journalEntryRepository;
    private final GeneralLedgerEntryRepository legacyGlRepo;
    private final CanonicalLedgerPostingService canonicalPostingService;
    private final LedgerBackfillService ledgerBackfillService;
    private final AccountingEngine accountingEngine;
    private final CfbosChartOfAccountsInitializer initializer;

    @Autowired(required = false) private LedgerEntryRepository legacyErpLedgerRepo;
    @Autowired(required = false) private InvoiceRepository invoiceRepository;
    @Autowired(required = false) private FinanceInvoiceRepository financeInvoiceRepository;
    @Autowired(required = false) private PaymentOrderRepository paymentOrderRepository;
    @Autowired(required = false) private EventInvoiceRepository eventInvoiceRepository;
    @Autowired(required = false) private EventExpenseRepository eventExpenseRepository;
    @Autowired(required = false) private SportsTournamentPlayerPaymentRepository sportsPaymentRepository;
    @Autowired(required = false) private TrainerSlotBookingRepository trainerBookingRepository;
    @Autowired(required = false) private FreshVendorSettlementRepository freshSettlementRepository;
    @Autowired(required = false) private MarketplaceSettlementRepository marketplaceSettlementRepository;
    @Autowired(required = false) private MarketOrderRepository marketOrderRepository;
    @Autowired(required = false) private CommerceSettlementRepository commerceSettlementRepository;
    @Autowired(required = false) private KittyPartyContributionRepository kittyContributionRepository;
    @Autowired(required = false) private KittyPartyRotationRepository kittyRotationRepository;

    public record LedgerIntegritySummary(
            int totalPostedEntries,
            BigDecimal totalDebits,
            BigDecimal totalCredits,
            BigDecimal debitCreditVariance,
            int unbalancedEntryCount,
            int missingSourceReferenceCount,
            int duplicateSourceReferenceCount,
            boolean balanced
    ) {}

    public record ModuleReconciliationLine(
            String moduleKey,
            String label,
            int sourceRecords,
            BigDecimal sourceAmount,
            int canonicalEntriesMatched,
            BigDecimal canonicalAmountMatched,
            int unpostedRecords,
            BigDecimal unpostedAmount,
            int issueCount,
            String status,
            List<String> sampleIssues
    ) {}

    public record ReconciliationReport(
            Long communityId,
            LocalDate generatedAt,
            String overallStatus,
            LedgerIntegritySummary ledgerIntegrity,
            List<ModuleReconciliationLine> modules,
            int totalUnpostedRecords,
            int totalIssues
    ) {}

    public record ReconcileActionResult(
            Long communityId,
            int entriesPosted,
            int skippedOrFailed,
            ReconciliationReport reportAfter
    ) {}

    @Transactional(readOnly = true)
    public ReconciliationReport generateReconciliationReport(Long communityId) {
        if (communityId == null) {
            throw new IllegalArgumentException("communityId is required");
        }
        List<JournalEntry> journalEntries = nonNullList(
                journalEntryRepository.findByFiscalYearCommunityIdOrderByEntryDateDesc(communityId));

        Map<String, JournalEntry> canonicalIndex = new LinkedHashMap<>();
        LedgerIntegritySummary integrity = evaluateLedgerIntegrity(journalEntries, canonicalIndex);

        List<ModuleReconciliationLine> modules = new ArrayList<>();
        modules.add(reconcileGeneralLedger(communityId, canonicalIndex));
        modules.add(reconcileLegacyErpLedger(communityId, canonicalIndex));
        modules.add(reconcileLegacyInvoices(communityId, canonicalIndex));
        modules.add(reconcileFinanceInvoices(communityId, canonicalIndex));
        modules.add(reconcilePaymentOrders(communityId, canonicalIndex));
        modules.add(reconcileEvents(communityId, canonicalIndex));
        modules.add(reconcileSports(communityId, canonicalIndex));
        modules.add(reconcileFreshSettlements(communityId, canonicalIndex));
        modules.add(reconcileMarketplaceAndCommerce(communityId, canonicalIndex));
        modules.add(reconcileKittyParty(communityId, canonicalIndex));

        int totalUnposted = modules.stream().mapToInt(ModuleReconciliationLine::unpostedRecords).sum();
        int totalIssues = modules.stream().mapToInt(ModuleReconciliationLine::issueCount).sum()
                + integrity.unbalancedEntryCount()
                + integrity.missingSourceReferenceCount()
                + integrity.duplicateSourceReferenceCount();

        String overallStatus;
        if (totalIssues > 0 || !integrity.balanced()) {
            overallStatus = "DISCREPANCY";
        } else if (totalUnposted > 0) {
            overallStatus = "UNPOSTED_PENDING";
        } else {
            overallStatus = "RECONCILED";
        }

        return new ReconciliationReport(
                communityId,
                LocalDate.now(),
                overallStatus,
                integrity,
                modules,
                totalUnposted,
                totalIssues
        );
    }

    @Transactional
    public ReconcileActionResult reconcileCommunity(Long communityId) {
        if (communityId == null) {
            throw new IllegalArgumentException("communityId is required");
        }
        initializer.ensureInitialized(communityId);

        int posted = 0;
        int skipped = 0;

        LedgerBackfillService.BackfillResult glBackfill = ledgerBackfillService.backfillCommunityLegacyEntries(communityId);
        posted += glBackfill.posted();

        Map<String, JournalEntry> idx = indexExistingEntries(communityId);

        // 1. Legacy ERP LedgerEntry
        if (legacyErpLedgerRepo != null) {
            List<LedgerEntry> rows = legacyErpLedgerRepo.findByCommunityIdOrderByPostedAtDesc(communityId, Pageable.unpaged())
                    .getContent();
            Map<String, List<LedgerEntry>> byJournal = new LinkedHashMap<>();
            for (LedgerEntry r : rows) {
                if (Boolean.TRUE.equals(r.getIsReversed())) continue;
                byJournal.computeIfAbsent(r.getJournalId(), k -> new ArrayList<>()).add(r);
            }
            for (Map.Entry<String, List<LedgerEntry>> e : byJournal.entrySet()) {
                List<LedgerEntry> group = e.getValue();
                BigDecimal dr = group.stream().filter(x -> "DEBIT".equalsIgnoreCase(x.getEntryType()))
                        .map(x -> nz(x.getAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal cr = group.stream().filter(x -> "CREDIT".equalsIgnoreCase(x.getEntryType()))
                        .map(x -> nz(x.getAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
                if (dr.signum() <= 0 || dr.compareTo(cr) != 0) {
                    skipped++;
                    continue;
                }
                long docId = LedgerBackfillService.deterministicPositiveId("ERP_LEDGER::" + e.getKey());
                if (hasKey(idx, SourceModule.BILLING, "LEGACY_ERP_JOURNAL", docId)) continue;
                try {
                    List<JournalEntryRequest.LineRequest> lines = group.stream()
                            .map(l -> JournalEntryRequest.LineRequest.builder()
                                    .accountCode(LedgerBackfillService.mapLegacyAccountCode(
                                            l.getAccount() != null ? l.getAccount().getAccountCode() : null))
                                    .debitAmount("DEBIT".equalsIgnoreCase(l.getEntryType()) ? nz(l.getAmount()) : BigDecimal.ZERO)
                                    .creditAmount("CREDIT".equalsIgnoreCase(l.getEntryType()) ? nz(l.getAmount()) : BigDecimal.ZERO)
                                    .narration(l.getNarration())
                                    .build())
                            .toList();
                    LocalDate date = group.get(0).getPostedAt() != null
                            ? group.get(0).getPostedAt().toLocalDate() : LocalDate.now();
                    accountingEngine.createAndPostJournalEntry(JournalEntryRequest.builder()
                            .communityId(communityId)
                            .entryDate(date)
                            .narration(group.get(0).getNarration() != null ? group.get(0).getNarration() : "Legacy ERP backfill")
                            .sourceModule(SourceModule.BILLING)
                            .sourceDocumentType("LEGACY_ERP_JOURNAL")
                            .sourceDocumentId(docId)
                            .lines(lines)
                            .build());
                    posted++;
                } catch (Exception ex) {
                    log.warn("[RECONCILE] Skipping legacy ERP journal {}: {}", e.getKey(), ex.getMessage());
                    skipped++;
                }
            }
        }

        // 2. Legacy Maintenance Invoices
        if (invoiceRepository != null) {
            for (Invoice inv : nonNullList(invoiceRepository.findByCommunityId(communityId))) {
                if (inv.getId() == null || "CANCELLED".equalsIgnoreCase(inv.getStatus())) continue;
                BigDecimal total = nz(inv.getTotalAmount());
                if (total.signum() <= 0) continue;
                if (hasAnyLegacyOrCanonicalInvoice(idx, inv.getId())) continue;
                BigDecimal tax = nz(inv.getCgst()).add(nz(inv.getSgst()));
                BigDecimal base = nz(inv.getTaxableAmount()).signum() > 0 ? nz(inv.getTaxableAmount()) : total.subtract(tax).max(BigDecimal.ZERO);
                if (postCmd(FinancialPostingCommand.builder()
                        .communityId(communityId)
                        .sourceModule(SourceModule.BILLING)
                        .sourceDocumentType("MAINTENANCE_INVOICE_ISSUED")
                        .sourceDocumentId(inv.getId())
                        .postingType(PostingType.RECEIVABLE_INVOICE_ISSUED)
                        .baseAmount(base)
                        .taxAmount(tax)
                        .entryDate(inv.getGeneratedAt() != null ? inv.getGeneratedAt().toLocalDate() : LocalDate.now())
                        .narration("Reconciled maintenance invoice: " + inv.getInvoiceNumber())
                        .build())) {
                    posted++;
                } else {
                    skipped++;
                }
            }
        }

        // 3. Finance Invoices
        if (financeInvoiceRepository != null) {
            for (FinanceInvoice fi : nonNullList(financeInvoiceRepository.findByCommunityIdOrderByDocDateDesc(communityId))) {
                if (fi.getId() == null || nz(fi.getGrandTotal()).signum() <= 0) continue;
                BigDecimal total = nz(fi.getGrandTotal());
                if (!hasKey(idx, SourceModule.BILLING, "FINANCE_INVOICE_ISSUED", fi.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId)
                            .sourceModule(SourceModule.BILLING)
                            .sourceDocumentType("FINANCE_INVOICE_ISSUED")
                            .sourceDocumentId(fi.getId())
                            .postingType(PostingType.RECEIVABLE_INVOICE_ISSUED)
                            .baseAmount(total)
                            .entryDate(fi.getDocDate() != null ? fi.getDocDate() : LocalDate.now())
                            .narration("Reconciled finance invoice issued: " + fi.getCode())
                            .build())) posted++; else skipped++;
                }
                if (("Paid".equalsIgnoreCase(fi.getStatus()) || fi.getPaymentRecordedAt() != null)
                        && !hasAnyFinancePaid(idx, fi.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId)
                            .sourceModule(SourceModule.BILLING)
                            .sourceDocumentType("FINANCE_INVOICE_PAID")
                            .sourceDocumentId(fi.getId())
                            .postingType(PostingType.PAYMENT_CAPTURED)
                            .baseAmount(total)
                            .entryDate(fi.getPaymentRecordedAt() != null ? fi.getPaymentRecordedAt().toLocalDate() : LocalDate.now())
                            .narration("Reconciled finance invoice payment: " + fi.getCode())
                            .clearReceivable(true)
                            .build())) posted++; else skipped++;
                }
            }
        }

        // 4. Unified Payment Orders
        if (paymentOrderRepository != null) {
            for (PaymentOrder po : paymentOrderRepository.findByCommunityId(communityId, Pageable.unpaged()).getContent()) {
                if (po.getId() == null || !isCapturedOrder(po)) continue;
                BigDecimal netAmount = nz(po.getAmount()).subtract(nz(po.getRefundedAmount())).max(BigDecimal.ZERO);
                if (netAmount.signum() <= 0) continue;
                SourceModule mod = po.getReferenceType() == PaymentReferenceType.MAINTENANCE_BILL
                        ? SourceModule.MAINTENANCE : CanonicalLedgerPostingService.toSourceModule(po.getReferenceType());
                String docType = (po.getGateway() != null ? po.getGateway().name() : "RAZORPAY") + "_ORDER";
                if (hasAnyOrderEntry(idx, docType, po.getId())) continue;
                PaymentChannel ch = po.getGateway() == PaymentGateway.MANUAL ? PaymentChannel.CASH : PaymentChannel.BANK;
                if (postCmd(FinancialPostingCommand.builder()
                        .communityId(communityId)
                        .sourceModule(mod)
                        .sourceDocumentType(docType)
                        .sourceDocumentId(po.getId())
                        .postingType(PostingType.PAYMENT_CAPTURED)
                        .paymentChannel(ch)
                        .baseAmount(netAmount)
                        .feeAmount(nz(po.getConvenienceFeeAmount()))
                        .entryDate(LocalDate.now())
                        .narration("Reconciled payment order #" + po.getId())
                        .clearReceivable(po.getReferenceType() == PaymentReferenceType.MAINTENANCE_BILL)
                        .build())) posted++; else skipped++;
            }
        }

        // 5. Events
        if (eventInvoiceRepository != null) {
            for (EventInvoice ei : nonNullList(eventInvoiceRepository.findByCommunityIdOrderByCreatedAtDesc(communityId))) {
                if (ei.getId() == null || "CANCELLED".equalsIgnoreCase(ei.getStatus()) || "VOID".equalsIgnoreCase(ei.getStatus())) continue;
                BigDecimal total = nz(ei.getTotalAmount());
                if (total.signum() <= 0) continue;
                BigDecimal tax = nz(ei.getTaxAmount());
                BigDecimal base = total.subtract(tax).max(BigDecimal.ZERO);
                if (!hasKey(idx, SourceModule.EVENTS, "EVENT_INVOICE_ISSUED", ei.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.EVENTS)
                            .sourceDocumentType("EVENT_INVOICE_ISSUED").sourceDocumentId(ei.getId())
                            .postingType(PostingType.PAYABLE_INVOICE_ISSUED)
                            .baseAmount(base).taxAmount(tax)
                            .entryDate(ei.getInvoiceDate() != null ? ei.getInvoiceDate() : LocalDate.now())
                            .narration("Reconciled event invoice: " + ei.getInvoiceNumber()).build())) posted++; else skipped++;
                }
                if ("PAID".equalsIgnoreCase(ei.getStatus()) && !hasKey(idx, SourceModule.EVENTS, "EVENT_INVOICE_PAID", ei.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.EVENTS)
                            .sourceDocumentType("EVENT_INVOICE_PAID").sourceDocumentId(ei.getId())
                            .postingType(PostingType.PAYABLE_INVOICE_PAID)
                            .baseAmount(total).entryDate(LocalDate.now())
                            .narration("Reconciled event invoice payment: " + ei.getInvoiceNumber()).build())) posted++; else skipped++;
                }
            }
        }
        if (eventExpenseRepository != null) {
            for (EventExpense ee : nonNullList(eventExpenseRepository.findByCommunityIdOrderByCreatedAtDesc(communityId))) {
                if (ee.getId() == null || "MEMBER_POOLED".equalsIgnoreCase(ee.getFundingSource())) continue;
                if (ee.getExpenseStatus() != EventExpense.ExpenseStatus.APPROVED && ee.getExpenseStatus() != EventExpense.ExpenseStatus.PAID) continue;
                if (ee.getAmount() == null || ee.getAmount() <= 0) continue;
                BigDecimal amt = BigDecimal.valueOf(ee.getAmount()).setScale(2, RoundingMode.HALF_UP);
                LocalDate dt = ee.getExpenseDate() != null ? ee.getExpenseDate() : LocalDate.now();
                if (!hasKey(idx, SourceModule.EVENTS, "EVENT_EXPENSE_APPROVED", ee.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.EVENTS)
                            .sourceDocumentType("EVENT_EXPENSE_APPROVED").sourceDocumentId(ee.getId())
                            .postingType(PostingType.EXPENSE_INCURRED).baseAmount(amt).entryDate(dt)
                            .narration("Reconciled event expense: " + ee.getDescription()).build())) posted++; else skipped++;
                }
                if (ee.getExpenseStatus() == EventExpense.ExpenseStatus.PAID
                        && !hasKey(idx, SourceModule.EVENTS, "EVENT_EXPENSE_PAID", ee.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.EVENTS)
                            .sourceDocumentType("EVENT_EXPENSE_PAID").sourceDocumentId(ee.getId())
                            .postingType(PostingType.EXPENSE_PAID).baseAmount(amt).entryDate(dt)
                            .narration("Reconciled event expense payment: " + ee.getDescription()).build())) posted++; else skipped++;
                }
            }
        }

        // 6. Sports
        if (sportsPaymentRepository != null) {
            for (SportsTournamentPlayerPayment sp : nonNullList(sportsPaymentRepository.findByCommunityId(communityId))) {
                if (sp.getId() == null || sp.getPaymentStatus() != SportsTournamentPlayerPayment.PaymentStatus.PAID) continue;
                BigDecimal amt = nz(sp.getAmount());
                if (amt.signum() <= 0 || hasKey(idx, SourceModule.SPORTS, "SPORTS_TOURNAMENT_PAYMENT", sp.getId())) continue;
                PaymentChannel ch = sp.getPaymentMode() == SportsTournamentPlayerPayment.PaymentMode.CASH
                        ? PaymentChannel.CASH : PaymentChannel.BANK;
                if (postCmd(FinancialPostingCommand.builder()
                        .communityId(communityId).sourceModule(SourceModule.SPORTS)
                        .sourceDocumentType("SPORTS_TOURNAMENT_PAYMENT").sourceDocumentId(sp.getId())
                        .postingType(PostingType.PAYMENT_CAPTURED).paymentChannel(ch).baseAmount(amt)
                        .entryDate(sp.getPaidAt() != null ? sp.getPaidAt().toLocalDate() : LocalDate.now())
                        .narration("Reconciled tournament payment: " + sp.getPlayerName()).build())) posted++; else skipped++;
            }
        }
        if (trainerBookingRepository != null) {
            for (TrainerSlotBooking tb : nonNullList(trainerBookingRepository.findByCommunityId(communityId))) {
                if (tb.getId() == null || !"CONFIRMED".equalsIgnoreCase(tb.getStatus())) continue;
                BigDecimal amt = nz(tb.getAmountPaid());
                if (amt.signum() <= 0 || hasKey(idx, SourceModule.SPORTS, "TRAINER_SLOT_BOOKING", tb.getId())) continue;
                if (postCmd(FinancialPostingCommand.builder()
                        .communityId(communityId).sourceModule(SourceModule.SPORTS)
                        .sourceDocumentType("TRAINER_SLOT_BOOKING").sourceDocumentId(tb.getId())
                        .postingType(PostingType.PAYMENT_CAPTURED).baseAmount(amt)
                        .entryDate(tb.getBookedAt() != null ? tb.getBookedAt().toLocalDate() : LocalDate.now())
                        .narration("Reconciled trainer slot booking #" + tb.getId()).build())) posted++; else skipped++;
            }
        }

        // 7. Mana Fresh Vendor Settlements
        if (freshSettlementRepository != null) {
            for (FreshVendorSettlement fs : nonNullList(freshSettlementRepository.findByCommunityId(communityId))) {
                if (fs.getId() == null) continue;
                if (fs.getStatus() != SettlementStatus.APPROVED && fs.getStatus() != SettlementStatus.PROCESSED) continue;
                if (nz(fs.getNetPayableAmount()).signum() > 0
                        && !hasKey(idx, SourceModule.MANA_FRESH, "FRESH_VENDOR_SETTLEMENT_APPROVED", fs.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.MANA_FRESH)
                            .sourceDocumentType("FRESH_VENDOR_SETTLEMENT_APPROVED").sourceDocumentId(fs.getId())
                            .postingType(PostingType.EXPENSE_INCURRED).baseAmount(nz(fs.getNetPayableAmount()))
                            .entryDate(LocalDate.now()).narration("Reconciled fresh settlement approved: " + fs.getSettlementReference()).build())) posted++; else skipped++;
                }
                BigDecimal comm = nz(fs.getManaCommissionAmount());
                BigDecimal gst = nz(fs.getGstOnCommissionAmount());
                BigDecimal tds = nz(fs.getTdsDeductedAmount());
                if (comm.add(gst).add(tds).signum() > 0
                        && !hasKey(idx, SourceModule.MANA_FRESH, "FRESH_VENDOR_SETTLEMENT_COMMISSION", fs.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.MANA_FRESH)
                            .sourceDocumentType("FRESH_VENDOR_SETTLEMENT_COMMISSION").sourceDocumentId(fs.getId())
                            .postingType(PostingType.VENDOR_SETTLEMENT_ACCRUED).baseAmount(BigDecimal.ZERO)
                            .feeAmount(comm).taxAmount(gst).withholdingTaxAmount(tds)
                            .entryDate(LocalDate.now()).narration("Reconciled fresh commission/tax: " + fs.getSettlementReference()).build())) posted++; else skipped++;
                }
                if (fs.getStatus() == SettlementStatus.PROCESSED && nz(fs.getNetPayableAmount()).signum() > 0
                        && !hasKey(idx, SourceModule.MANA_FRESH, "FRESH_VENDOR_SETTLEMENT_PAID", fs.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.MANA_FRESH)
                            .sourceDocumentType("FRESH_VENDOR_SETTLEMENT_PAID").sourceDocumentId(fs.getId())
                            .postingType(PostingType.EXPENSE_PAID).baseAmount(nz(fs.getNetPayableAmount()))
                            .entryDate(LocalDate.now()).narration("Reconciled fresh settlement paid: " + fs.getSettlementReference()).build())) posted++; else skipped++;
                }
            }
        }

        // 8. Marketplace & Commerce Settlements
        if (marketplaceSettlementRepository != null) {
            for (MarketplaceSettlementRecord ms : nonNullList(marketplaceSettlementRepository.findByCommunityId(communityId))) {
                if (ms.getId() == null || ms.getStatus() != MarketplaceSettlementRecord.SettlementStatus.SETTLED) continue;
                BigDecimal net = nz(ms.getNetPayoutAmount());
                BigDecimal fee = nz(ms.getPlatformFee());
                BigDecimal tax = nz(ms.getTaxDeduction());
                if (net.add(fee).add(tax).signum() > 0
                        && !hasKey(idx, SourceModule.MARKETPLACE, "MARKET_SETTLEMENT_ACCRUED", ms.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.MARKETPLACE)
                            .sourceDocumentType("MARKET_SETTLEMENT_ACCRUED").sourceDocumentId(ms.getId())
                            .postingType(PostingType.VENDOR_SETTLEMENT_ACCRUED)
                            .baseAmount(net).feeAmount(fee).withholdingTaxAmount(tax)
                            .entryDate(LocalDate.now()).narration("Reconciled marketplace settlement: " + ms.getOrderNumber()).build())) posted++; else skipped++;
                }
                if (net.signum() > 0 && !hasKey(idx, SourceModule.MARKETPLACE, "MARKET_SETTLEMENT_PAID", ms.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.MARKETPLACE)
                            .sourceDocumentType("MARKET_SETTLEMENT_PAID").sourceDocumentId(ms.getId())
                            .postingType(PostingType.EXPENSE_PAID).baseAmount(net)
                            .entryDate(LocalDate.now()).narration("Reconciled marketplace payout: " + ms.getOrderNumber()).build())) posted++; else skipped++;
                }
            }
        }
        if (marketOrderRepository != null) {
            for (MarketOrder mo : marketOrderRepository.findByCommunityId(communityId, Pageable.unpaged()).getContent()) {
                if (mo.getId() == null || mo.getPaymentMethod() != MarketOrder.PaymentMethod.CASH_ON_HANDOVER) continue;
                if (mo.getStatus() != MarketOrder.OrderStatus.DELIVERED && mo.getStatus() != MarketOrder.OrderStatus.COMPLETED) continue;
                BigDecimal comm = nz(mo.getTotalAmount()).multiply(new BigDecimal("0.02")).setScale(2, RoundingMode.HALF_UP);
                if (comm.signum() > 0 && !hasKey(idx, SourceModule.MARKETPLACE, "MARKET_COD_COMMISSION", mo.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.MARKETPLACE)
                            .sourceDocumentType("MARKET_COD_COMMISSION").sourceDocumentId(mo.getId())
                            .postingType(PostingType.PARTNER_COMMISSION_ACCRUED)
                            .paymentChannel(PaymentChannel.PARTNER_RECEIVABLE).baseAmount(comm)
                            .entryDate(LocalDate.now()).narration("Reconciled marketplace COD commission: " + mo.getOrderNumber()).build())) posted++; else skipped++;
                }
            }
        }
        if (commerceSettlementRepository != null) {
            for (CommerceSettlement cs : nonNullList(commerceSettlementRepository.findByCommunityIdOrderByCycleEndDateDesc(communityId))) {
                if (cs.getId() == null) continue;
                BigDecimal net = nz(cs.getNetPayout());
                BigDecimal fee = nz(cs.getPlatformFee());
                if (net.add(fee).signum() > 0
                        && !hasKey(idx, SourceModule.MARKETPLACE, "COMMERCE_SETTLEMENT_ACCRUED", cs.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.MARKETPLACE)
                            .sourceDocumentType("COMMERCE_SETTLEMENT_ACCRUED").sourceDocumentId(cs.getId())
                            .postingType(PostingType.VENDOR_SETTLEMENT_ACCRUED)
                            .baseAmount(net).feeAmount(fee).entryDate(LocalDate.now())
                            .narration("Reconciled commerce settlement: " + cs.getSettlementNumber()).build())) posted++; else skipped++;
                }
                if ("PAID".equalsIgnoreCase(cs.getStatus()) && net.signum() > 0
                        && !hasKey(idx, SourceModule.MARKETPLACE, "COMMERCE_SETTLEMENT_PAID", cs.getId())) {
                    if (postCmd(FinancialPostingCommand.builder()
                            .communityId(communityId).sourceModule(SourceModule.MARKETPLACE)
                            .sourceDocumentType("COMMERCE_SETTLEMENT_PAID").sourceDocumentId(cs.getId())
                            .postingType(PostingType.EXPENSE_PAID).baseAmount(net).entryDate(LocalDate.now())
                            .narration("Reconciled commerce payout: " + cs.getSettlementNumber()).build())) posted++; else skipped++;
                }
            }
        }

        // 9. Kitty Party Contributions & Payouts
        if (kittyContributionRepository != null) {
            for (KittyPartyContribution kc : nonNullList(kittyContributionRepository.findByCommunityId(communityId))) {
                if (kc.getId() == null || !isPaidContribution(kc) || nz(kc.getRecordedAmount()).signum() <= 0) continue;
                if (hasKey(idx, SourceModule.SOCIAL_CIRCLES, "KITTY_CONTRIBUTION", kc.getId())) continue;
                if (postCmd(FinancialPostingCommand.builder()
                        .communityId(communityId).sourceModule(SourceModule.SOCIAL_CIRCLES)
                        .sourceDocumentType("KITTY_CONTRIBUTION").sourceDocumentId(kc.getId())
                        .postingType(PostingType.KITTY_CONTRIBUTION_RECORDED).baseAmount(nz(kc.getRecordedAmount()))
                        .entryDate(LocalDate.now())
                        .narration("Reconciled kitty contribution #" + kc.getId()).build())) posted++; else skipped++;
            }
        }
        if (kittyRotationRepository != null) {
            for (KittyPartyRotation kr : nonNullList(kittyRotationRepository.findByCommunityId(communityId))) {
                if (kr.getId() == null || !"DISBURSED".equalsIgnoreCase(kr.getRotationStatus())) continue;
                if (hasKey(idx, SourceModule.SOCIAL_CIRCLES, "KITTY_PAYOUT", kr.getId())) continue;
                BigDecimal pot = resolveRotationPotAmount(kr);
                if (pot.signum() <= 0) continue;
                if (postCmd(FinancialPostingCommand.builder()
                        .communityId(communityId).sourceModule(SourceModule.SOCIAL_CIRCLES)
                        .sourceDocumentType("KITTY_PAYOUT").sourceDocumentId(kr.getId())
                        .postingType(PostingType.KITTY_PAYOUT_RECORDED).baseAmount(pot)
                        .entryDate(kr.getDisbursedAt() != null ? kr.getDisbursedAt().toLocalDate() : LocalDate.now())
                        .narration("Reconciled kitty payout #" + kr.getId()).build())) posted++; else skipped++;
            }
        }

        return new ReconcileActionResult(communityId, posted, skipped, generateReconciliationReport(communityId));
    }

    private LedgerIntegritySummary evaluateLedgerIntegrity(
            List<JournalEntry> journalEntries,
            Map<String, JournalEntry> canonicalIndex) {
        int postedCount = 0;
        BigDecimal totalDebits = BigDecimal.ZERO;
        BigDecimal totalCredits = BigDecimal.ZERO;
        int unbalanced = 0;
        int missingSource = 0;
        int duplicates = 0;

        for (JournalEntry je : journalEntries) {
            // A reversed entry stays in the books next to the entry that cancels it.
            if (je.getStatus() == JournalEntryStatus.POSTED || je.getStatus() == JournalEntryStatus.REVERSED) {
                postedCount++;
                BigDecimal dr = nz(je.getTotalDebit());
                BigDecimal cr = nz(je.getTotalCredit());
                totalDebits = totalDebits.add(dr);
                totalCredits = totalCredits.add(cr);
                boolean headerMismatch = dr.compareTo(cr) != 0;
                boolean linesMismatch = false;
                List<JournalLine> lines = je.getLines();
                if (lines != null && !lines.isEmpty()) {
                    BigDecimal ldr = lines.stream().map(l -> nz(l.getDebitAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal lcr = lines.stream().map(l -> nz(l.getCreditAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
                    linesMismatch = ldr.compareTo(dr) != 0 || lcr.compareTo(cr) != 0 || ldr.compareTo(lcr) != 0;
                }
                if (headerMismatch || linesMismatch) {
                    unbalanced++;
                }
            }
            if (je.getSourceModule() == null
                    || je.getSourceDocumentType() == null || je.getSourceDocumentType().isBlank()
                    || je.getSourceDocumentId() == null) {
                missingSource++;
            } else {
                String k = key(je.getSourceModule(), je.getSourceDocumentType(), je.getSourceDocumentId());
                if (canonicalIndex.containsKey(k)) {
                    duplicates++;
                } else {
                    canonicalIndex.put(k, je);
                }
            }
        }
        BigDecimal variance = totalDebits.subtract(totalCredits).abs();
        boolean balanced = variance.signum() == 0 && unbalanced == 0;
        return new LedgerIntegritySummary(
                postedCount, totalDebits, totalCredits, variance, unbalanced, missingSource, duplicates, balanced);
    }

    private ModuleReconciliationLine reconcileGeneralLedger(Long communityId, Map<String, JournalEntry> idx) {
        List<GeneralLedgerEntry> rows = nonNullList(legacyGlRepo.findByCommunityIdOrderByEntryDateDesc(communityId));
        Map<String, List<GeneralLedgerEntry>> grouped = new LinkedHashMap<>();
        for (GeneralLedgerEntry row : rows) {
            String refType = row.getReferenceType() != null ? row.getReferenceType() : "GENERAL";
            String refId = row.getReferenceId() != null ? row.getReferenceId() : String.valueOf(row.getId());
            grouped.computeIfAbsent(refType + "::" + refId, k -> new ArrayList<>()).add(row);
        }
        BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0;
        BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0;
        BigDecimal unpostedAmt = BigDecimal.ZERO;
        int issues = 0;
        List<String> samples = new ArrayList<>();

        for (Map.Entry<String, List<GeneralLedgerEntry>> entry : grouped.entrySet()) {
            List<GeneralLedgerEntry> grp = entry.getValue();
            BigDecimal dr = grp.stream().map(r -> nz(r.getDebit())).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cr = grp.stream().map(r -> nz(r.getCredit())).reduce(BigDecimal.ZERO, BigDecimal::add);
            srcAmt = srcAmt.add(dr);
            if (dr.signum() <= 0 || dr.compareTo(cr) != 0) {
                issues++;
                addSample(samples, "Unbalanced GL group " + entry.getKey() + " (DR=" + dr + ", CR=" + cr + ")");
                continue;
            }
            GeneralLedgerEntry first = grp.get(0);
            String refType = first.getReferenceType() != null ? first.getReferenceType() : "GENERAL";
            String refId = first.getReferenceId() != null ? first.getReferenceId() : String.valueOf(first.getId());
            SourceModule mod = LedgerBackfillService.mapLegacyModule(refType);
            String legacyDocType = "LEGACY_GL_" + refType;
            if (legacyDocType.length() > 50) legacyDocType = legacyDocType.substring(0, 50);
            long docId = LedgerBackfillService.deterministicPositiveId(entry.getKey());
            if (hasKey(idx, mod, legacyDocType, docId) || hasCanonicalAlias(idx, refType, refId)) {
                matched++;
                matchedAmt = matchedAmt.add(dr);
            } else {
                unposted++;
                unpostedAmt = unpostedAmt.add(dr);
                addSample(samples, "Unposted general_ledger_entry group " + entry.getKey() + " (" + dr + ")");
            }
        }
        return line("GENERAL_LEDGER_ENTRY", "Maintenance general_ledger_entry vs CFBOS",
                grouped.size(), srcAmt, matched, matchedAmt, unposted, unpostedAmt, issues, samples);
    }

    private ModuleReconciliationLine reconcileLegacyErpLedger(Long communityId, Map<String, JournalEntry> idx) {
        if (legacyErpLedgerRepo == null) {
            return emptyLine("LEGACY_LEDGER_ENTRY", "Legacy Society ERP ledger_entry vs CFBOS");
        }
        List<LedgerEntry> rows = legacyErpLedgerRepo.findByCommunityIdOrderByPostedAtDesc(communityId, Pageable.unpaged()).getContent();
        Map<String, List<LedgerEntry>> byJournal = new LinkedHashMap<>();
        for (LedgerEntry r : rows) {
            if (Boolean.TRUE.equals(r.getIsReversed())) continue;
            byJournal.computeIfAbsent(r.getJournalId(), k -> new ArrayList<>()).add(r);
        }
        BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0; BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0; BigDecimal unpostedAmt = BigDecimal.ZERO;
        int issues = 0;
        List<String> samples = new ArrayList<>();
        for (Map.Entry<String, List<LedgerEntry>> e : byJournal.entrySet()) {
            BigDecimal dr = e.getValue().stream().filter(x -> "DEBIT".equalsIgnoreCase(x.getEntryType()))
                    .map(x -> nz(x.getAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cr = e.getValue().stream().filter(x -> "CREDIT".equalsIgnoreCase(x.getEntryType()))
                    .map(x -> nz(x.getAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
            srcAmt = srcAmt.add(dr);
            if (dr.signum() <= 0 || dr.compareTo(cr) != 0) {
                issues++;
                addSample(samples, "Unbalanced legacy journal " + e.getKey() + " (DR=" + dr + ", CR=" + cr + ")");
                continue;
            }
            long docId = LedgerBackfillService.deterministicPositiveId("ERP_LEDGER::" + e.getKey());
            if (hasKey(idx, SourceModule.BILLING, "LEGACY_ERP_JOURNAL", docId)) {
                matched++; matchedAmt = matchedAmt.add(dr);
            } else {
                unposted++; unpostedAmt = unpostedAmt.add(dr);
                addSample(samples, "Unposted legacy ledger_entry journal " + e.getKey() + " (" + dr + ")");
            }
        }
        return line("LEGACY_LEDGER_ENTRY", "Legacy Society ERP ledger_entry vs CFBOS",
                byJournal.size(), srcAmt, matched, matchedAmt, unposted, unpostedAmt, issues, samples);
    }

    private ModuleReconciliationLine reconcileLegacyInvoices(Long communityId, Map<String, JournalEntry> idx) {
        if (invoiceRepository == null) {
            return emptyLine("LEGACY_MAINTENANCE_INVOICE", "Legacy Maintenance Invoices (invoice)");
        }
        List<Invoice> rows = nonNullList(invoiceRepository.findByCommunityId(communityId)).stream()
                .filter(i -> i.getId() != null && !"CANCELLED".equalsIgnoreCase(i.getStatus()) && nz(i.getTotalAmount()).signum() > 0)
                .toList();
        BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0; BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0; BigDecimal unpostedAmt = BigDecimal.ZERO;
        List<String> samples = new ArrayList<>();
        for (Invoice inv : rows) {
            BigDecimal amt = nz(inv.getTotalAmount());
            srcAmt = srcAmt.add(amt);
            if (hasAnyLegacyOrCanonicalInvoice(idx, inv.getId())) {
                matched++; matchedAmt = matchedAmt.add(amt);
            } else {
                unposted++; unpostedAmt = unpostedAmt.add(amt);
                addSample(samples, "Unposted maintenance invoice " + inv.getInvoiceNumber() + " (" + amt + ")");
            }
        }
        return line("LEGACY_MAINTENANCE_INVOICE", "Legacy Maintenance Invoices (invoice)",
                rows.size(), srcAmt, matched, matchedAmt, unposted, unpostedAmt, 0, samples);
    }

    private ModuleReconciliationLine reconcileFinanceInvoices(Long communityId, Map<String, JournalEntry> idx) {
        if (financeInvoiceRepository == null) {
            return emptyLine("FINANCE_INVOICE", "Finance Invoices (finance_invoice)");
        }
        List<FinanceInvoice> rows = nonNullList(financeInvoiceRepository.findByCommunityIdOrderByDocDateDesc(communityId)).stream()
                .filter(i -> i.getId() != null && nz(i.getGrandTotal()).signum() > 0).toList();
        int srcCount = 0; BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0; BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0; BigDecimal unpostedAmt = BigDecimal.ZERO;
        List<String> samples = new ArrayList<>();
        for (FinanceInvoice fi : rows) {
            BigDecimal amt = nz(fi.getGrandTotal());
            srcCount++; srcAmt = srcAmt.add(amt);
            if (hasKey(idx, SourceModule.BILLING, "FINANCE_INVOICE_ISSUED", fi.getId())) {
                matched++; matchedAmt = matchedAmt.add(amt);
            } else {
                unposted++; unpostedAmt = unpostedAmt.add(amt);
                addSample(samples, "Unposted finance invoice issued " + fi.getCode());
            }
            if ("Paid".equalsIgnoreCase(fi.getStatus()) || fi.getPaymentRecordedAt() != null) {
                srcCount++; srcAmt = srcAmt.add(amt);
                if (hasAnyFinancePaid(idx, fi.getId())) {
                    matched++; matchedAmt = matchedAmt.add(amt);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(amt);
                    addSample(samples, "Unposted finance invoice payment " + fi.getCode());
                }
            }
        }
        return line("FINANCE_INVOICE", "Finance Invoices (finance_invoice)",
                srcCount, srcAmt, matched, matchedAmt, unposted, unpostedAmt, 0, samples);
    }

    private ModuleReconciliationLine reconcilePaymentOrders(Long communityId, Map<String, JournalEntry> idx) {
        if (paymentOrderRepository == null) {
            return emptyLine("PAYMENT_ORDER", "Payment Orders (payment_order)");
        }
        List<PaymentOrder> rows = paymentOrderRepository.findByCommunityId(communityId, Pageable.unpaged()).getContent()
                .stream().filter(this::isCapturedOrder).toList();
        BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0; BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0; BigDecimal unpostedAmt = BigDecimal.ZERO;
        List<String> samples = new ArrayList<>();
        for (PaymentOrder po : rows) {
            BigDecimal net = nz(po.getAmount()).subtract(nz(po.getRefundedAmount())).max(BigDecimal.ZERO);
            if (net.signum() <= 0) continue;
            srcAmt = srcAmt.add(net);
            String docType = (po.getGateway() != null ? po.getGateway().name() : "RAZORPAY") + "_ORDER";
            if (hasAnyOrderEntry(idx, docType, po.getId())) {
                matched++; matchedAmt = matchedAmt.add(net);
            } else {
                unposted++; unpostedAmt = unpostedAmt.add(net);
                addSample(samples, "Unposted payment order #" + po.getId() + " (" + docType + ", " + net + ")");
            }
        }
        return line("PAYMENT_ORDER", "Payment Orders (payment_order)",
                rows.size(), srcAmt, matched, matchedAmt, unposted, unpostedAmt, 0, samples);
    }

    private ModuleReconciliationLine reconcileEvents(Long communityId, Map<String, JournalEntry> idx) {
        int srcCount = 0; BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0; BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0; BigDecimal unpostedAmt = BigDecimal.ZERO;
        List<String> samples = new ArrayList<>();
        if (eventInvoiceRepository != null) {
            for (EventInvoice ei : nonNullList(eventInvoiceRepository.findByCommunityIdOrderByCreatedAtDesc(communityId))) {
                if (ei.getId() == null || "CANCELLED".equalsIgnoreCase(ei.getStatus()) || "VOID".equalsIgnoreCase(ei.getStatus())) continue;
                BigDecimal total = nz(ei.getTotalAmount());
                if (total.signum() <= 0) continue;
                srcCount++; srcAmt = srcAmt.add(total);
                if (hasKey(idx, SourceModule.EVENTS, "EVENT_INVOICE_ISSUED", ei.getId())) {
                    matched++; matchedAmt = matchedAmt.add(total);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(total);
                    addSample(samples, "Unposted event invoice #" + ei.getId());
                }
                if ("PAID".equalsIgnoreCase(ei.getStatus())) {
                    srcCount++; srcAmt = srcAmt.add(total);
                    if (hasKey(idx, SourceModule.EVENTS, "EVENT_INVOICE_PAID", ei.getId())) {
                        matched++; matchedAmt = matchedAmt.add(total);
                    } else {
                        unposted++; unpostedAmt = unpostedAmt.add(total);
                        addSample(samples, "Unposted event invoice payment #" + ei.getId());
                    }
                }
            }
        }
        if (eventExpenseRepository != null) {
            for (EventExpense ee : nonNullList(eventExpenseRepository.findByCommunityIdOrderByCreatedAtDesc(communityId))) {
                if (ee.getId() == null || "MEMBER_POOLED".equalsIgnoreCase(ee.getFundingSource())) continue;
                if (ee.getExpenseStatus() != EventExpense.ExpenseStatus.APPROVED && ee.getExpenseStatus() != EventExpense.ExpenseStatus.PAID) continue;
                if (ee.getAmount() == null || ee.getAmount() <= 0) continue;
                BigDecimal amt = BigDecimal.valueOf(ee.getAmount()).setScale(2, RoundingMode.HALF_UP);
                srcCount++; srcAmt = srcAmt.add(amt);
                if (hasKey(idx, SourceModule.EVENTS, "EVENT_EXPENSE_APPROVED", ee.getId())) {
                    matched++; matchedAmt = matchedAmt.add(amt);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(amt);
                    addSample(samples, "Unposted event expense #" + ee.getId());
                }
                if (ee.getExpenseStatus() == EventExpense.ExpenseStatus.PAID) {
                    srcCount++; srcAmt = srcAmt.add(amt);
                    if (hasKey(idx, SourceModule.EVENTS, "EVENT_EXPENSE_PAID", ee.getId())) {
                        matched++; matchedAmt = matchedAmt.add(amt);
                    } else {
                        unposted++; unpostedAmt = unpostedAmt.add(amt);
                        addSample(samples, "Unposted event expense payout #" + ee.getId());
                    }
                }
            }
        }
        return line("EVENTS", "Events Invoices, Expenses & Payments",
                srcCount, srcAmt, matched, matchedAmt, unposted, unpostedAmt, 0, samples);
    }

    private ModuleReconciliationLine reconcileSports(Long communityId, Map<String, JournalEntry> idx) {
        int srcCount = 0; BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0; BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0; BigDecimal unpostedAmt = BigDecimal.ZERO;
        List<String> samples = new ArrayList<>();
        if (sportsPaymentRepository != null) {
            for (SportsTournamentPlayerPayment sp : nonNullList(sportsPaymentRepository.findByCommunityId(communityId))) {
                if (sp.getId() == null || sp.getPaymentStatus() != SportsTournamentPlayerPayment.PaymentStatus.PAID) continue;
                BigDecimal amt = nz(sp.getAmount());
                if (amt.signum() <= 0) continue;
                srcCount++; srcAmt = srcAmt.add(amt);
                if (hasKey(idx, SourceModule.SPORTS, "SPORTS_TOURNAMENT_PAYMENT", sp.getId())) {
                    matched++; matchedAmt = matchedAmt.add(amt);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(amt);
                    addSample(samples, "Unposted tournament payment #" + sp.getId());
                }
            }
        }
        if (trainerBookingRepository != null) {
            for (TrainerSlotBooking tb : nonNullList(trainerBookingRepository.findByCommunityId(communityId))) {
                if (tb.getId() == null || !"CONFIRMED".equalsIgnoreCase(tb.getStatus())) continue;
                BigDecimal amt = nz(tb.getAmountPaid());
                if (amt.signum() <= 0) continue;
                srcCount++; srcAmt = srcAmt.add(amt);
                if (hasKey(idx, SourceModule.SPORTS, "TRAINER_SLOT_BOOKING", tb.getId())) {
                    matched++; matchedAmt = matchedAmt.add(amt);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(amt);
                    addSample(samples, "Unposted trainer booking #" + tb.getId());
                }
            }
        }
        return line("SPORTS", "Sports Tournament & Trainer Payments",
                srcCount, srcAmt, matched, matchedAmt, unposted, unpostedAmt, 0, samples);
    }

    private ModuleReconciliationLine reconcileFreshSettlements(Long communityId, Map<String, JournalEntry> idx) {
        if (freshSettlementRepository == null) {
            return emptyLine("MANA_FRESH", "Mana Fresh Vendor Settlements & Commission");
        }
        int srcCount = 0; BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0; BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0; BigDecimal unpostedAmt = BigDecimal.ZERO;
        List<String> samples = new ArrayList<>();
        for (FreshVendorSettlement fs : nonNullList(freshSettlementRepository.findByCommunityId(communityId))) {
            if (fs.getId() == null) continue;
            if (fs.getStatus() != SettlementStatus.APPROVED && fs.getStatus() != SettlementStatus.PROCESSED) continue;
            BigDecimal net = nz(fs.getNetPayableAmount());
            if (net.signum() > 0) {
                srcCount++; srcAmt = srcAmt.add(net);
                if (hasKey(idx, SourceModule.MANA_FRESH, "FRESH_VENDOR_SETTLEMENT_APPROVED", fs.getId())) {
                    matched++; matchedAmt = matchedAmt.add(net);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(net);
                    addSample(samples, "Unposted fresh settlement approval " + fs.getSettlementReference());
                }
            }
            BigDecimal commTax = nz(fs.getManaCommissionAmount()).add(nz(fs.getGstOnCommissionAmount())).add(nz(fs.getTdsDeductedAmount()));
            if (commTax.signum() > 0) {
                srcCount++; srcAmt = srcAmt.add(commTax);
                if (hasKey(idx, SourceModule.MANA_FRESH, "FRESH_VENDOR_SETTLEMENT_COMMISSION", fs.getId())) {
                    matched++; matchedAmt = matchedAmt.add(commTax);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(commTax);
                    addSample(samples, "Unposted fresh commission/tax " + fs.getSettlementReference());
                }
            }
            if (fs.getStatus() == SettlementStatus.PROCESSED && net.signum() > 0) {
                srcCount++; srcAmt = srcAmt.add(net);
                if (hasKey(idx, SourceModule.MANA_FRESH, "FRESH_VENDOR_SETTLEMENT_PAID", fs.getId())) {
                    matched++; matchedAmt = matchedAmt.add(net);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(net);
                    addSample(samples, "Unposted fresh settlement payout " + fs.getSettlementReference());
                }
            }
        }
        return line("MANA_FRESH", "Mana Fresh Vendor Settlements & Commission",
                srcCount, srcAmt, matched, matchedAmt, unposted, unpostedAmt, 0, samples);
    }

    private ModuleReconciliationLine reconcileMarketplaceAndCommerce(Long communityId, Map<String, JournalEntry> idx) {
        int srcCount = 0; BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0; BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0; BigDecimal unpostedAmt = BigDecimal.ZERO;
        List<String> samples = new ArrayList<>();
        if (marketplaceSettlementRepository != null) {
            for (MarketplaceSettlementRecord ms : nonNullList(marketplaceSettlementRepository.findByCommunityId(communityId))) {
                if (ms.getId() == null || ms.getStatus() != MarketplaceSettlementRecord.SettlementStatus.SETTLED) continue;
                BigDecimal grossSplit = nz(ms.getNetPayoutAmount()).add(nz(ms.getPlatformFee())).add(nz(ms.getTaxDeduction()));
                if (grossSplit.signum() > 0) {
                    srcCount++; srcAmt = srcAmt.add(grossSplit);
                    if (hasKey(idx, SourceModule.MARKETPLACE, "MARKET_SETTLEMENT_ACCRUED", ms.getId())) {
                        matched++; matchedAmt = matchedAmt.add(grossSplit);
                    } else {
                        unposted++; unpostedAmt = unpostedAmt.add(grossSplit);
                        addSample(samples, "Unposted marketplace settlement " + ms.getSettlementReference());
                    }
                }
            }
        }
        if (marketOrderRepository != null) {
            for (MarketOrder mo : marketOrderRepository.findByCommunityId(communityId, Pageable.unpaged()).getContent()) {
                if (mo.getId() == null || mo.getPaymentMethod() != MarketOrder.PaymentMethod.CASH_ON_HANDOVER) continue;
                if (mo.getStatus() != MarketOrder.OrderStatus.DELIVERED && mo.getStatus() != MarketOrder.OrderStatus.COMPLETED) continue;
                BigDecimal comm = nz(mo.getTotalAmount()).multiply(new BigDecimal("0.02")).setScale(2, RoundingMode.HALF_UP);
                if (comm.signum() <= 0) continue;
                srcCount++; srcAmt = srcAmt.add(comm);
                if (hasKey(idx, SourceModule.MARKETPLACE, "MARKET_COD_COMMISSION", mo.getId())) {
                    matched++; matchedAmt = matchedAmt.add(comm);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(comm);
                    addSample(samples, "Unposted marketplace COD commission " + mo.getOrderNumber());
                }
            }
        }
        if (commerceSettlementRepository != null) {
            for (CommerceSettlement cs : nonNullList(commerceSettlementRepository.findByCommunityIdOrderByCycleEndDateDesc(communityId))) {
                if (cs.getId() == null) continue;
                BigDecimal grossSplit = nz(cs.getNetPayout()).add(nz(cs.getPlatformFee()));
                if (grossSplit.signum() > 0) {
                    srcCount++; srcAmt = srcAmt.add(grossSplit);
                    if (hasKey(idx, SourceModule.MARKETPLACE, "COMMERCE_SETTLEMENT_ACCRUED", cs.getId())) {
                        matched++; matchedAmt = matchedAmt.add(grossSplit);
                    } else {
                        unposted++; unpostedAmt = unpostedAmt.add(grossSplit);
                        addSample(samples, "Unposted commerce settlement " + cs.getSettlementNumber());
                    }
                }
                if ("PAID".equalsIgnoreCase(cs.getStatus()) && nz(cs.getNetPayout()).signum() > 0) {
                    srcCount++; srcAmt = srcAmt.add(nz(cs.getNetPayout()));
                    if (hasKey(idx, SourceModule.MARKETPLACE, "COMMERCE_SETTLEMENT_PAID", cs.getId())) {
                        matched++; matchedAmt = matchedAmt.add(nz(cs.getNetPayout()));
                    } else {
                        unposted++; unpostedAmt = unpostedAmt.add(nz(cs.getNetPayout()));
                        addSample(samples, "Unposted commerce payout " + cs.getSettlementNumber());
                    }
                }
            }
        }
        return line("MARKETPLACE", "Marketplace Commissions & Commerce Settlements",
                srcCount, srcAmt, matched, matchedAmt, unposted, unpostedAmt, 0, samples);
    }

    private ModuleReconciliationLine reconcileKittyParty(Long communityId, Map<String, JournalEntry> idx) {
        int srcCount = 0; BigDecimal srcAmt = BigDecimal.ZERO;
        int matched = 0; BigDecimal matchedAmt = BigDecimal.ZERO;
        int unposted = 0; BigDecimal unpostedAmt = BigDecimal.ZERO;
        int issues = 0;
        List<String> samples = new ArrayList<>();

        Map<Long, BigDecimal> cycleCollected = new HashMap<>();
        Map<Long, BigDecimal> cycleDisbursed = new HashMap<>();

        if (kittyContributionRepository != null) {
            for (KittyPartyContribution kc : nonNullList(kittyContributionRepository.findByCommunityId(communityId))) {
                if (kc.getId() == null || !isPaidContribution(kc)) continue;
                BigDecimal amt = nz(kc.getRecordedAmount());
                if (amt.signum() <= 0) continue;
                if (kc.getCycle() != null && kc.getCycle().getId() != null) {
                    cycleCollected.merge(kc.getCycle().getId(), amt, BigDecimal::add);
                }
                srcCount++; srcAmt = srcAmt.add(amt);
                if (hasKey(idx, SourceModule.SOCIAL_CIRCLES, "KITTY_CONTRIBUTION", kc.getId())) {
                    matched++; matchedAmt = matchedAmt.add(amt);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(amt);
                    addSample(samples, "Unposted kitty contribution #" + kc.getId());
                }
            }
        }
        if (kittyRotationRepository != null) {
            for (KittyPartyRotation kr : nonNullList(kittyRotationRepository.findByCommunityId(communityId))) {
                if (kr.getId() == null || !"DISBURSED".equalsIgnoreCase(kr.getRotationStatus())) continue;
                BigDecimal pot = resolveRotationPotAmount(kr);
                if (pot.signum() <= 0) continue;
                if (kr.getCycle() != null && kr.getCycle().getId() != null) {
                    cycleDisbursed.merge(kr.getCycle().getId(), pot, BigDecimal::add);
                }
                srcCount++; srcAmt = srcAmt.add(pot);
                if (hasKey(idx, SourceModule.SOCIAL_CIRCLES, "KITTY_PAYOUT", kr.getId())) {
                    matched++; matchedAmt = matchedAmt.add(pot);
                } else {
                    unposted++; unpostedAmt = unpostedAmt.add(pot);
                    addSample(samples, "Unposted kitty payout #" + kr.getId());
                }
            }
        }
        for (Map.Entry<Long, BigDecimal> disbursed : cycleDisbursed.entrySet()) {
            BigDecimal collected = cycleCollected.getOrDefault(disbursed.getKey(), BigDecimal.ZERO);
            if (disbursed.getValue().compareTo(collected) > 0) {
                issues++;
                addSample(samples, "Kitty cycle #" + disbursed.getKey()
                        + " disbursed (" + disbursed.getValue() + ") exceeds collected contributions (" + collected + ")");
            }
        }
        return line("KITTY_PARTY", "Kitty Party Member Contributions & Payouts",
                srcCount, srcAmt, matched, matchedAmt, unposted, unpostedAmt, issues, samples);
    }

    private Map<String, JournalEntry> indexExistingEntries(Long communityId) {
        Map<String, JournalEntry> map = new LinkedHashMap<>();
        for (JournalEntry je : nonNullList(journalEntryRepository.findByFiscalYearCommunityIdOrderByEntryDateDesc(communityId))) {
            // A document whose entry was reversed on purpose has been dealt with: it is not posted a second time.
            if (je.getSourceModule() != null && je.getSourceDocumentType() != null && je.getSourceDocumentId() != null) {
                map.putIfAbsent(key(je.getSourceModule(), je.getSourceDocumentType(), je.getSourceDocumentId()), je);
            }
        }
        return map;
    }

    private boolean postCmd(FinancialPostingCommand cmd) {
        return canonicalPostingService.postOrSkipIfUninitialized(cmd).isPresent();
    }

    private boolean hasAnyLegacyOrCanonicalInvoice(Map<String, JournalEntry> idx, Long invoiceId) {
        long legacyGlId = LedgerBackfillService.deterministicPositiveId("INVOICE::" + invoiceId);
        return hasKey(idx, SourceModule.BILLING, "MAINTENANCE_INVOICE_ISSUED", invoiceId)
                || hasKey(idx, SourceModule.MAINTENANCE, "MAINTENANCE_INVOICE_ISSUED", invoiceId)
                || hasKey(idx, SourceModule.BILLING, "FINANCE_INVOICE_ISSUED", invoiceId)
                || hasKey(idx, SourceModule.BILLING, "LEGACY_GL_INVOICE", legacyGlId);
    }

    private boolean hasAnyFinancePaid(Map<String, JournalEntry> idx, Long invoiceId) {
        long legacyGlId = LedgerBackfillService.deterministicPositiveId("PAYMENT::" + invoiceId);
        return hasKey(idx, SourceModule.BILLING, "FINANCE_INVOICE_PAID", invoiceId)
                || hasKey(idx, SourceModule.MAINTENANCE, "FINANCE_INVOICE_PAID", invoiceId)
                || hasKey(idx, SourceModule.PAYMENT, "LEGACY_GL_PAYMENT", legacyGlId);
    }

    private boolean hasAnyOrderEntry(Map<String, JournalEntry> idx, String docType, Long orderId) {
        for (SourceModule m : SourceModule.values()) {
            if (hasKey(idx, m, docType, orderId)) return true;
        }
        return false;
    }

    private boolean hasCanonicalAlias(Map<String, JournalEntry> idx, String refType, String refId) {
        Long parsedId = LedgerBackfillService.parseTrailingId(refId);
        if (parsedId == null) return false;
        return switch (refType.toUpperCase()) {
            case "INVOICE" -> hasKey(idx, SourceModule.BILLING, "FINANCE_INVOICE_ISSUED", parsedId)
                    || hasKey(idx, SourceModule.BILLING, "MAINTENANCE_INVOICE_ISSUED", parsedId)
                    || hasKey(idx, SourceModule.MAINTENANCE, "WEBHOOK_INV", parsedId);
            case "PAYMENT", "INVOICE_PAYMENT" -> hasKey(idx, SourceModule.BILLING, "FINANCE_INVOICE_PAID", parsedId)
                    || hasKey(idx, SourceModule.MAINTENANCE, "WEBHOOK_INV", parsedId)
                    || hasKey(idx, SourceModule.BILLING, "WEBHOOK_CFBOS_INV", parsedId);
            case "CHEQUE_CLEAR" -> hasKey(idx, SourceModule.MAINTENANCE, "CHEQUE_CLEAR", parsedId);
            case "CHEQUE_BOUNCE" -> hasKey(idx, SourceModule.MAINTENANCE, "CHEQUE_BOUNCE", parsedId);
            case "CHEQUE_BOUNCE_FEE" -> hasKey(idx, SourceModule.MAINTENANCE, "CHEQUE_BOUNCE_FEE", parsedId);
            case "CREDIT_NOTE" -> hasKey(idx, SourceModule.BILLING, "CREDIT_NOTE", parsedId);
            case "VENDOR_BILL" -> hasKey(idx, SourceModule.VENDOR, "SOCIETY_VENDOR_BILL_PAID", parsedId);
            default -> false;
        };
    }

    private boolean isCapturedOrder(PaymentOrder po) {
        return po.getStatus() == PaymentOrderStatus.SUCCESS
                || po.getStatus() == PaymentOrderStatus.PARTIALLY_REFUNDED;
    }

    private boolean isPaidContribution(KittyPartyContribution kc) {
        return "PAID".equalsIgnoreCase(kc.getPaymentStatus()) || "VERIFIED".equalsIgnoreCase(kc.getPaymentStatus());
    }

    private BigDecimal resolveRotationPotAmount(KittyPartyRotation kr) {
        KittyPartyCycle cycle = kr.getCycle();
        if (cycle == null) return BigDecimal.ZERO;
        if (kittyContributionRepository != null && cycle.getId() != null && kr.getPeriodNumber() != null) {
            BigDecimal collected = nonNullList(kittyContributionRepository
                    .findByCycleIdAndPeriodNumber(cycle.getId(), kr.getPeriodNumber())).stream()
                    .filter(this::isPaidContribution)
                    .map(c -> nz(c.getRecordedAmount()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (collected.signum() > 0) return collected;
        }
        return (cycle.getContributionAmount() != null && cycle.getMemberCount() != null)
                ? cycle.getContributionAmount().multiply(BigDecimal.valueOf(cycle.getMemberCount()))
                : BigDecimal.ZERO;
    }

    private static ModuleReconciliationLine emptyLine(String key, String label) {
        return new ModuleReconciliationLine(key, label, 0, BigDecimal.ZERO, 0, BigDecimal.ZERO, 0, BigDecimal.ZERO, 0, "RECONCILED", List.of());
    }

    private static ModuleReconciliationLine line(
            String key, String label, int srcCount, BigDecimal srcAmt,
            int matched, BigDecimal matchedAmt, int unposted, BigDecimal unpostedAmt,
            int issues, List<String> samples) {
        String status = issues > 0 ? "DISCREPANCY" : (unposted > 0 ? "UNPOSTED" : "RECONCILED");
        return new ModuleReconciliationLine(key, label, srcCount, srcAmt, matched, matchedAmt, unposted, unpostedAmt, issues, status, samples);
    }

    private static void addSample(List<String> samples, String msg) {
        if (samples.size() < MAX_SAMPLE_ISSUES) {
            samples.add(msg);
        }
    }

    private static boolean hasKey(Map<String, JournalEntry> idx, SourceModule mod, String docType, Long docId) {
        return docId != null && idx.containsKey(key(mod, docType, docId));
    }

    private static String key(SourceModule mod, String docType, Long docId) {
        return mod.name() + "::" + docType + "::" + docId;
    }

    private static BigDecimal nz(BigDecimal val) {
        return val != null ? val : BigDecimal.ZERO;
    }

    private static <T> List<T> nonNullList(List<T> list) {
        return list != null ? list : List.of();
    }
}
