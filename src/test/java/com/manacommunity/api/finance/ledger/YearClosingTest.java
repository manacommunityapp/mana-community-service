package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.dto.FiscalYearDto;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.accounting.service.CfbosChartOfAccountsInitializer;
import com.manacommunity.api.cfbos.accounting.service.FinancialReportService;
import com.manacommunity.api.cfbos.accounting.service.FinancialReportService.BalanceSheet;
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

/** A closed year keeps its own figures, and the next one starts with exactly what was left. */
@Import({AccountingEngine.class, CfbosChartOfAccountsInitializer.class, FiscalYearService.class, TrialBalanceService.class,
        FinancialReportService.class, DocumentSequenceService.class})
class YearClosingTest extends BaseRepositoryTest {

    @Autowired private TestEntityManager em;
    @Autowired private AccountingEngine engine;
    @Autowired private CfbosChartOfAccountsInitializer initializer;
    @Autowired private FinancialReportService reports;
    @Autowired private TrialBalanceService trialBalances;
    @Autowired private FiscalYearService years;
    @Autowired private FiscalYearRepository yearRepository;
    @Autowired private AccountRepository accounts;
    /** Its table is not part of the test database. */
    @MockitoBean private CommunitySettingsRepository settings;

    private Long society;
    private FiscalYear first;

    @BeforeEach
    void aSocietyWith50InTheBankAndNothingElse() {
        Community community = TestDataBuilder.community();
        community.setId(null);
        community.setType("APARTMENT");
        community.setInviteCode(UUID.randomUUID().toString().substring(0, 8));
        society = em.persistAndFlush(community).getId();
        initializer.ensureInitialized(society);
        first = current();
        opening("1110", "50.00");
        opening("3000", "50.00");
        em.flush();
    }

    @Test
    void everyYearKeepsItsFiguresAfterItIsClosed() {
        post("1110", "4100", "100.00", first.getStartDate());
        post("5000", "1110", "30.00", first.getStartDate());
        assertFigures(first, "150.00", "120.00", "70.00");

        close(first);
        FiscalYear second = current();
        int start = second.getStartDate().getYear();
        assertThat(second.getName()).isEqualTo(start + "-" + String.valueOf(start + 1).substring(2));

        assertFigures(first, "150.00", "120.00", "70.00");
        assertFigures(second, "120.00", "120.00", "0");

        post("5000", "1110", "20.00", second.getStartDate());
        assertFigures(second, "120.00", "100.00", "-20.00");
        close(second);

        assertFigures(first, "150.00", "120.00", "70.00");
        assertFigures(second, "120.00", "100.00", "-20.00");
        assertFigures(current(), "100.00", "100.00", "0");
    }

    @Test
    void anAccountThatEndsAtZeroStartsTheNextYearAtZero() {
        opening("2000", "50.00");
        opening("3000", "0");
        post("2000", "1110", "50.00", first.getStartDate());

        close(first);

        BalanceSheet sheet = reports.generateBalanceSheet(current().getId());
        assertThat(sheet.getTotalAssets()).isEqualByComparingTo("0");
        assertThat(sheet.getTotalLiabilities()).isEqualByComparingTo("0");
        assertThat(sheet.getTotalEquity()).isEqualByComparingTo("0");
    }

    @Test
    void aNextYearThatIsAlreadyThereIsUsedWhateverItsName() {
        Long ready = years.create(FiscalYearDto.builder().name("Our second year").startDate(first.getEndDate().plusDays(1))
                .endDate(first.getEndDate().plusYears(1)).isCurrent(false).build(), society).getId();

        assertThat(years.closeFiscalYearAndRollover(first.getId(), 5L)).containsEntry("nextFiscalYearId", ready);

        assertThat(current().getId()).isEqualTo(ready);
        assertThat(yearRepository.findByCommunityIdOrderByStartDateDesc(society)).hasSize(2);
        post("1110", "4100", "10.00", current().getStartDate());
        assertFigures(current(), "60.00", "60.00", "10.00");
    }

    @Test
    void aYearIsNotClosedBeforeTheOneBeforeIt() {
        Long next = years.create(FiscalYearDto.builder().name("Next").startDate(first.getEndDate().plusDays(1))
                .endDate(first.getEndDate().plusYears(1)).isCurrent(true).build(), society).getId();

        assertThatThrownBy(() -> years.closeFiscalYearAndRollover(next, 5L))
                .isInstanceOf(CfbosException.class).hasMessageContaining(first.getName());

        close(first);
        assertThat(current().getId()).isEqualTo(next);
        close(current());
    }

    private void assertFigures(FiscalYear year, String trialBalance, String assets, String surplus) {
        assertThat(trialBalances.generate(year.getId()).getTotalDebit()).isEqualByComparingTo(trialBalance);
        assertThat(trialBalances.generate(year.getId()).getTotalCredit()).isEqualByComparingTo(trialBalance);
        BalanceSheet sheet = reports.generateBalanceSheet(year.getId());
        assertThat(sheet.getTotalAssets()).isEqualByComparingTo(assets);
        assertThat(sheet.getTotalLiabilities().add(sheet.getTotalEquity())).isEqualByComparingTo(assets);
        assertThat(reports.generateProfitAndLoss(year.getId()).getNetProfit()).isEqualByComparingTo(surplus);
    }

    private void close(FiscalYear year) {
        em.flush();
        years.closeFiscalYearAndRollover(year.getId(), 5L);
        em.flush();
    }

    private FiscalYear current() {
        return yearRepository.findByIsCurrentTrueAndCommunityId(society).orElseThrow();
    }

    private void opening(String code, String amount) {
        accounts.findByCommunityIdAndCode(society, code).orElseThrow().setOpeningBalance(new BigDecimal(amount));
    }

    private void post(String debit, String credit, String amount, LocalDate date) {
        engine.createAndPostJournalEntry(JournalEntryRequest.builder().communityId(society).entryDate(date)
                .narration("Test").sourceModule(SourceModule.EXPENSE)
                .lines(List.of(
                        JournalEntryRequest.LineRequest.builder().accountCode(debit).debitAmount(new BigDecimal(amount)).build(),
                        JournalEntryRequest.LineRequest.builder().accountCode(credit).creditAmount(new BigDecimal(amount)).build()))
                .build());
    }
}
