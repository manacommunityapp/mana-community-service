package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus;
import com.manacommunity.api.cfbos.accounting.enums.JournalEntryType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.accounting.service.CfbosChartOfAccountsInitializer;
import com.manacommunity.api.cfbos.accounting.service.FinancialReportService;
import com.manacommunity.api.cfbos.accounting.service.FiscalYearService;
import com.manacommunity.api.cfbos.accounting.service.TrialBalanceService;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.cfbos.shared.sequence.service.DocumentSequenceService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunitySettingsRepository;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** After an entry is reversed, every figure is what it was before the entry. */
@Import({AccountingEngine.class, CfbosChartOfAccountsInitializer.class, FiscalYearService.class, TrialBalanceService.class,
        FinancialReportService.class, DocumentSequenceService.class})
class JournalReversalTest extends BaseRepositoryTest {

    private static final LocalDate TODAY = LocalDate.now();

    @Autowired private TestEntityManager em;
    @Autowired private AccountingEngine engine;
    @Autowired private CfbosChartOfAccountsInitializer initializer;
    @Autowired private TrialBalanceService trialBalances;
    @Autowired private FinancialReportService reports;
    @Autowired private FiscalYearService years;
    @Autowired private FiscalYearRepository yearRepository;
    @Autowired private JournalEntryRepository entries;
    @Autowired private AccountRepository accounts;
    /** Its table is not part of the test database. */
    @MockitoBean private CommunitySettingsRepository settings;

    private Long society;
    private Long year;

    @BeforeEach
    void aSocietyThatEarned100AndSpent30() {
        Community community = TestDataBuilder.community();
        community.setId(null);
        community.setType("APARTMENT");
        community.setInviteCode(UUID.randomUUID().toString().substring(0, 8));
        society = em.persistAndFlush(community).getId();
        initializer.ensureInitialized(society);
        year = yearRepository.findByIsCurrentTrueAndCommunityId(society).orElseThrow().getId();
        engine.createAndPostJournalEntry(entry("1110", "4100", "100.00", 1L));
        engine.createAndPostJournalEntry(entry("5000", "1110", "30.00", 2L));
        em.flush();
        assertFiguresAreBackToTheStart();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = 77)
    void reversingAnExpenseBringsEveryFigureBack(Long document) {
        JournalEntry original = engine.createAndPostJournalEntry(entry("5000", "1110", "12.00", document));
        assertThat(profitAndLoss().getTotalExpense()).isEqualByComparingTo("42.00");

        JournalEntry reversal = engine.reverseJournalEntry(original.getId(), "Mistake");
        em.flush();

        assertFiguresAreBackToTheStart();
        assertThat(reversal.getId()).isNotEqualTo(original.getId());
        assertThat(reversal.getReversalOfId()).isEqualTo(original.getId());
        assertThat(reversal.getEntryType()).isEqualTo(JournalEntryType.REVERSING);
        assertThat(reversal.getStatus()).isEqualTo(JournalEntryStatus.POSTED);
        assertThat(original.getStatus()).isEqualTo(JournalEntryStatus.REVERSED);
        assertThat(original.getReversalOfId()).isNull();
    }

    @Test
    void reversingIncomeBringsEveryFigureBack() {
        JournalEntry original = engine.createAndPostJournalEntry(entry("1110", "4100", "55.00", 78L));

        engine.reverseJournalEntry(original.getId(), "Mistake");
        em.flush();

        assertFiguresAreBackToTheStart();
    }

    @Test
    void anEntryIsReversedOnlyOnce() {
        JournalEntry original = engine.createAndPostJournalEntry(entry("5000", "1110", "12.00", 77L));
        JournalEntry reversal = engine.reverseJournalEntry(original.getId(), "Mistake");

        assertThatThrownBy(() -> engine.reverseJournalEntry(original.getId(), "Again")).isInstanceOf(CfbosException.class);
        assertThatThrownBy(() -> engine.reverseJournalEntry(reversal.getId(), "Undo"))
                .isInstanceOf(CfbosException.class).hasMessageContaining("itself a reversal");

        assertFiguresAreBackToTheStart();
    }

    @Test
    void theDocumentIsNotPostedAgainAfterItsEntryWasReversed() {
        JournalEntry original = engine.createAndPostJournalEntry(entry("5000", "1110", "12.00", 77L));
        engine.reverseJournalEntry(original.getId(), "Mistake");

        assertThat(engine.createAndPostJournalEntry(entry("5000", "1110", "12.00", 77L)).getId()).isEqualTo(original.getId());

        assertFiguresAreBackToTheStart();
    }

    @Test
    void closingTheYearCarriesNothingOverFromAReversedEntry() {
        JournalEntry original = engine.createAndPostJournalEntry(entry("5000", "1110", "12.00", 77L));
        engine.reverseJournalEntry(original.getId(), "Mistake");
        em.flush();

        assertThat((BigDecimal) years.closeFiscalYearAndRollover(year, 5L).get("netSurplusTransferredToEquity"))
                .isEqualByComparingTo("70.00");
        assertThat(accounts.findByCommunityIdAndCode(society, "1110").orElseThrow().getOpeningBalance())
                .isEqualByComparingTo("70.00");
    }

    @Test
    void anEntryThatWasOnlyMarkedAsReversedCanStillBeReversed() {
        JournalEntry original = engine.createAndPostJournalEntry(entry("5000", "1110", "12.00", 77L));
        original.setStatus(JournalEntryStatus.REVERSED);
        original.setEntryType(JournalEntryType.REVERSING);
        original.setReversalOfId(original.getId());
        em.flush();
        assertThat(profitAndLoss().getTotalExpense()).isEqualByComparingTo("42.00");

        JournalEntry reversal = engine.reverseJournalEntry(original.getId(), "Mistake");
        em.flush();

        assertFiguresAreBackToTheStart();
        assertThat(reversal.getReversalOfId()).isEqualTo(original.getId());
        assertThat(original.getReversalOfId()).isNull();
        assertThat(original.getEntryType()).isEqualTo(JournalEntryType.STANDARD);
        assertThatThrownBy(() -> engine.reverseJournalEntry(original.getId(), "Again")).isInstanceOf(CfbosException.class);
    }

    @Test
    void theReversalKeepsTheCostCentre() {
        accounts.findByCommunityIdAndCode(society, "5000").orElseThrow().setRequiresCostCenter(true);
        JournalEntryRequest request = entry("5000", "1110", "12.00", 77L);
        request.getLines().get(0).setCostCenterId(9L);
        JournalEntry original = engine.createAndPostJournalEntry(request);

        JournalEntry reversal = engine.reverseJournalEntry(original.getId(), "Mistake");

        assertThat(reversal.getLines().get(0).getCostCenterId()).isEqualTo(9L);
    }

    private void assertFiguresAreBackToTheStart() {
        assertThat(balance("1110")).isEqualByComparingTo("70.00");
        assertThat(balance("5000")).isEqualByComparingTo("30.00");
        assertThat(balance("4100")).isEqualByComparingTo("100.00");
        assertThat(trialBalances.generate(year).getTotalDebit()).isEqualByComparingTo("100.00");
        assertThat(trialBalances.generate(year).getTotalCredit()).isEqualByComparingTo("100.00");
        assertThat(profitAndLoss().getTotalIncome()).isEqualByComparingTo("100.00");
        assertThat(profitAndLoss().getTotalExpense()).isEqualByComparingTo("30.00");
        assertThat(sum(entries.sumPostedIncomeCreditsByCommunityGroupedByModule(society))).isEqualByComparingTo("100.00");
        assertThat(sum(entries.sumPostedExpenseDebitsByCommunityGroupedByModule(society))).isEqualByComparingTo("30.00");
    }

    private FinancialReportService.ProfitAndLoss profitAndLoss() {
        return reports.generateProfitAndLoss(year);
    }

    private BigDecimal balance(String code) {
        return accounts.findByCommunityIdAndCode(society, code).orElseThrow().getCurrentBalance();
    }

    private static BigDecimal sum(List<Object[]> rows) {
        return rows.stream().map(row -> (BigDecimal) row[1]).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private JournalEntryRequest entry(String debit, String credit, String amount, Long document) {
        return JournalEntryRequest.builder().communityId(society).entryDate(TODAY).narration("Test")
                .sourceModule(SourceModule.EXPENSE).sourceDocumentType(document == null ? null : "EXPENSE").sourceDocumentId(document)
                .lines(List.of(
                        JournalEntryRequest.LineRequest.builder().accountCode(debit).debitAmount(new BigDecimal(amount)).build(),
                        JournalEntryRequest.LineRequest.builder().accountCode(credit).creditAmount(new BigDecimal(amount)).build()))
                .build();
    }
}
