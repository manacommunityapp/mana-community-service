package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.AccountingPeriodRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.accounting.service.CfbosChartOfAccountsInitializer;
import com.manacommunity.api.cfbos.accounting.service.LedgerBackfillService;
import com.manacommunity.api.cfbos.dashboard.dto.CommunityFinanceSummaryResponse;
import com.manacommunity.api.cfbos.dashboard.service.CommunityFinanceDashboardService;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.cfbos.shared.sequence.service.DocumentSequenceService;
import com.manacommunity.api.finance.central.dto.CentralFinanceSummaryResponse;
import com.manacommunity.api.finance.central.service.CentralFinanceDashboardService;
import com.manacommunity.api.finance.cod.CodCollectionRecord;
import com.manacommunity.api.finance.cod.CodCollectionService;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.office.CashCountService;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@Import({
        CfbosChartOfAccountsInitializer.class,
        DocumentSequenceService.class,
        AccountingEngine.class,
        CanonicalLedgerPostingService.class,
        LedgerBackfillService.class,
        CentralFinanceDashboardService.class,
        CodCollectionService.class,
        CashCountService.class
})
@DisplayName("CFBOS Canonical Ledger H2 JPA Integration Test")
class CfbosLedgerJpaIntegrationTest extends BaseRepositoryTest {

    @Autowired private TestEntityManager em;
    @Autowired private CfbosChartOfAccountsInitializer initializer;
    @Autowired private CanonicalLedgerPostingService postingService;
    @Autowired private LedgerBackfillService backfillService;
    @Autowired private AccountRepository accountRepository;
    @Autowired private FiscalYearRepository fiscalYearRepository;
    @Autowired private AccountingPeriodRepository periodRepository;
    @Autowired private JournalEntryRepository journalEntryRepository;
    @Autowired private GeneralLedgerEntryRepository legacyGlRepository;
    @Autowired private CentralFinanceDashboardService centralDashboardService;
    @Autowired private CodCollectionService codCollectionService;
    @Autowired private CashCountService cashCountService;

    @MockitoBean
    private CommunityFinanceDashboardService cfbosDashboardService;

    @Test
    @DisplayName("Auto-initializes Chart of Accounts, persists multi-module entries idempotently, backfills legacy GL, and rolls up CentralFinanceDashboardService from H2")
    void endToEndCanonicalLedgerPersistenceAndDashboardAggregation() {
        Community community = TestDataBuilder.community();
        community.setId(null);
        community.setType("APARTMENT");
        Community savedCommunity = em.persistAndFlush(community);
        Long cid = savedCommunity.getId();

        when(cfbosDashboardService.getSummary(cid)).thenReturn(
                CommunityFinanceSummaryResponse.builder()
                        .communityId(cid)
                        .totalBilled(BigDecimal.ZERO)
                        .totalCollected(BigDecimal.ZERO)
                        .totalOutstanding(BigDecimal.ZERO)
                        .totalOverdue(BigDecimal.ZERO)
                        .totalExpenses(BigDecimal.ZERO)
                        .approvedExpenses(BigDecimal.ZERO)
                        .pendingExpenses(BigDecimal.ZERO)
                        .pendingInvoices(0L)
                        .overdueInvoices(0L)
                        .build());

        // 1. Canonical posting auto-initializes CoA, Fiscal Year & 12 Periods on first call
        Optional<JournalEntry> firstEvent = postingService.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(cid)
                .sourceModule(SourceModule.EVENTS)
                .sourceDocumentType("EVENT_INVOICE")
                .sourceDocumentId(1001L)
                .postingType(PostingType.PAYMENT_CAPTURED)
                .baseAmount(new BigDecimal("1500.00"))
                .entryDate(LocalDate.now())
                .narration("Community festival pass")
                .build());

        assertThat(firstEvent).isPresent();
        assertThat(accountRepository.findByCommunityIdAndCode(cid, "4200")).isPresent();
        assertThat(fiscalYearRepository.findByIsCurrentTrueAndCommunityId(cid)).isPresent();
        assertThat(periodRepository.findAll()).hasSize(12);

        // 2. Idempotent repeat returns exact same JournalEntry ID without duplicating lines
        Optional<JournalEntry> duplicate = postingService.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(cid)
                .sourceModule(SourceModule.EVENTS)
                .sourceDocumentType("EVENT_INVOICE")
                .sourceDocumentId(1001L)
                .postingType(PostingType.PAYMENT_CAPTURED)
                .baseAmount(new BigDecimal("1500.00"))
                .entryDate(LocalDate.now())
                .narration("Community festival pass")
                .build());
        assertThat(duplicate).isPresent();
        assertThat(duplicate.get().getId()).isEqualTo(firstEvent.get().getId());

        // Re-running initializer explicitly is a no-op
        CfbosChartOfAccountsInitializer.InitializationResult reinit = initializer.ensureInitialized(cid);
        assertThat(reinit.accountsCreated()).isZero();
        assertThat(reinit.periodsCreated()).isZero();

        // 3. Post across Mana Fresh, Home Services, Trips (with fee), and Expenses
        postingService.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(cid)
                .sourceModule(SourceModule.MANA_FRESH)
                .sourceDocumentType("FRESH_SETTLEMENT")
                .sourceDocumentId(1002L)
                .postingType(PostingType.PAYMENT_CAPTURED)
                .baseAmount(new BigDecimal("800.00"))
                .entryDate(LocalDate.now())
                .narration("Fresh batch settlement")
                .build());

        postingService.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(cid)
                .sourceModule(SourceModule.HOME_SERVICES)
                .sourceDocumentType("HOME_SETTLEMENT")
                .sourceDocumentId(1003L)
                .postingType(PostingType.PAYMENT_CAPTURED)
                .baseAmount(new BigDecimal("600.00"))
                .entryDate(LocalDate.now())
                .narration("Home service split settlement")
                .build());

        postingService.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(cid)
                .sourceModule(SourceModule.TRIPS)
                .sourceDocumentType("MOBILITY_TRIP")
                .sourceDocumentId(1004L)
                .postingType(PostingType.PAYMENT_CAPTURED)
                .baseAmount(new BigDecimal("450.00"))
                .feeAmount(new BigDecimal("50.00"))
                .entryDate(LocalDate.now())
                .narration("Carpool & cab fare")
                .build());

        postingService.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(cid)
                .sourceModule(SourceModule.VENDOR)
                .sourceDocumentType("VENDOR_STAFF_INVOICE")
                .sourceDocumentId(1005L)
                .postingType(PostingType.EXPENSE_INCURRED)
                .baseAmount(new BigDecimal("300.00"))
                .entryDate(LocalDate.now())
                .narration("Vendor staff attendance expense")
                .build());

        // 4. Insert historical legacy GL entries (one balanced pair + one unbalanced orphan) and backfill
        legacyGlRepository.save(GeneralLedgerEntry.builder()
                .communityId(cid).accountCode("1010").debit(new BigDecimal("250.00"))
                .credit(BigDecimal.ZERO).referenceType("BILL_INVOICE").referenceId("LEGACY-1")
                .entryDate(LocalDate.now()).description("Legacy maintenance collection").build());
        legacyGlRepository.save(GeneralLedgerEntry.builder()
                .communityId(cid).accountCode("3100").debit(BigDecimal.ZERO)
                .credit(new BigDecimal("250.00")).referenceType("BILL_INVOICE").referenceId("LEGACY-1")
                .entryDate(LocalDate.now()).description("Legacy maintenance collection").build());
        legacyGlRepository.save(GeneralLedgerEntry.builder()
                .communityId(cid).accountCode("1010").debit(new BigDecimal("99.00"))
                .credit(BigDecimal.ZERO).referenceType("BROKEN").referenceId("UNBALANCED-1")
                .entryDate(LocalDate.now()).description("Broken legacy entry").build());

        LedgerBackfillService.BackfillResult backfillResult = backfillService.backfillCommunityLegacyEntries(cid);
        assertThat(backfillResult.groupsScanned()).isEqualTo(2);
        assertThat(backfillResult.posted()).isEqualTo(1);
        assertThat(backfillResult.skipped()).isEqualTo(1);

        em.flush();
        em.clear();

        // 5. CentralFinanceDashboardService aggregates persisted JournalEntries cleanly from H2
        CentralFinanceSummaryResponse summary = centralDashboardService.getSummary(cid);
        assertThat(summary.getEventsTotalCollected()).isEqualByComparingTo("1500.00");
        assertThat(summary.getManaFreshTotalCollected()).isEqualByComparingTo("800.00");
        assertThat(summary.getHomeServicesTotalCollected()).isEqualByComparingTo("600.00");
        assertThat(summary.getModuleLedgerExpenses()).isEqualByComparingTo("300.00");
        assertThat(summary.getLedgerPostedEntriesCount()).isGreaterThanOrEqualTo(6L);

        // Verify backfilled legacy GL group landed under SourceModule.BILLING in JournalEntryRepository
        assertThat(journalEntryRepository.sumPostedIncomeCreditsByCommunityGroupedByModule(cid))
                .anySatisfy(row -> {
                    assertThat(row[0]).isEqualTo(SourceModule.BILLING);
                    assertThat((BigDecimal) row[1]).isEqualByComparingTo("250.00");
                });

        // 6. Verify COD H2 persistence, idempotency, shortage hand-in, bank deposit, and CoA 1020/1210 provisioning
        assertThat(accountRepository.findByCommunityIdAndCode(cid, "1020")).isPresent();
        assertThat(accountRepository.findByCommunityIdAndCode(cid, "1210")).isPresent();

        CodCollectionRecord cod = codCollectionService.recordCodCollected(
                cid, "FRESH", 501L, "FR-501", 88L, "Rider One", 10L, new BigDecimal("500.00"));
        CodCollectionRecord duplicateCod = codCollectionService.recordCodCollected(
                cid, "FRESH", 501L, "FR-501", 88L, "Rider One", 10L, new BigDecimal("500.00"));
        assertThat(duplicateCod.getId()).isEqualTo(cod.getId());

        CodCollectionService.RemitResult remit = codCollectionService.remitRiderBatch(
                cid, java.util.List.of(cod.getId()), new BigDecimal("480.00"), "Treas", "Rs 20 short change");
        assertThat(remit.varianceAmount()).isEqualByComparingTo("-20.00");

        CodCollectionService.DepositResult dep = codCollectionService.depositToBank(
                cid, java.util.List.of(cod.getId()), "DEP-501", "Banked");
        assertThat(dep.depositedTotal()).isEqualByComparingTo("480.00");
        assertThat(codCollectionService.summary(cid, null).totalShortageVariance()).isEqualByComparingTo("20.00");
    }
}
