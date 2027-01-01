package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.accounting.service.CfbosChartOfAccountsInitializer;
import com.manacommunity.api.cfbos.accounting.service.FinancialReportService;
import com.manacommunity.api.cfbos.accounting.service.FinancialReportService.BalanceSheet;
import com.manacommunity.api.cfbos.accounting.service.FinancialReportService.ProfitAndLoss;
import com.manacommunity.api.cfbos.accounting.service.FinancialReportService.ReportLine;
import com.manacommunity.api.cfbos.accounting.service.FiscalYearService;
import com.manacommunity.api.cfbos.accounting.service.TrialBalanceService;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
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

/** The balance sheet and the profit and loss keep the sign of every account, and the two sides of the balance sheet agree. */
@Import({AccountingEngine.class, CfbosChartOfAccountsInitializer.class, FiscalYearService.class, TrialBalanceService.class,
        FinancialReportService.class, DocumentSequenceService.class})
class FinancialReportSignsTest extends BaseRepositoryTest {

    @Autowired private TestEntityManager em;
    @Autowired private AccountingEngine engine;
    @Autowired private CfbosChartOfAccountsInitializer initializer;
    @Autowired private FinancialReportService reports;
    @Autowired private FiscalYearService years;
    @Autowired private FiscalYearRepository yearRepository;
    /** Its table is not part of the test database. */
    @MockitoBean private CommunitySettingsRepository settings;

    private Long society;
    private Long year;

    @BeforeEach
    void aSocietyWithEmptyBooks() {
        Community community = TestDataBuilder.community();
        community.setId(null);
        community.setType("APARTMENT");
        community.setInviteCode(UUID.randomUUID().toString().substring(0, 8));
        society = em.persistAndFlush(community).getId();
        initializer.ensureInitialized(society);
        year = currentYear();
    }

    @Test
    void anOverdrawnBankIsAMinusAndTheDeficitBalancesIt() {
        post("5000", "1110", "1.00");

        BalanceSheet sheet = reports.generateBalanceSheet(year);

        assertThat(sheet.getTotalAssets()).isEqualByComparingTo("-1.00");
        assertThat(sheet.getTotalLiabilities()).isEqualByComparingTo("0");
        assertThat(sheet.getSurplusForYear()).isEqualByComparingTo("-1.00");
        assertThat(sheet.getEquityLines()).extracting(ReportLine::getAccountName).containsExactly("Deficit for the year");
        assertBothSidesAgree(sheet);
    }

    @Test
    void anUnpaidBillIsBalancedByTheDeficit() {
        post("5000", "2000", "10.00");

        BalanceSheet sheet = reports.generateBalanceSheet(year);

        assertThat(sheet.getTotalAssets()).isEqualByComparingTo("0");
        assertThat(sheet.getTotalLiabilities()).isEqualByComparingTo("10.00");
        assertThat(sheet.getTotalEquity()).isEqualByComparingTo("-10.00");
        assertBothSidesAgree(sheet);
    }

    @Test
    void aBillPaidTwiceIsAMinusInWhatIsOwed() {
        post("1110", "4100", "100.00");
        post("2000", "1110", "15.00");

        BalanceSheet sheet = reports.generateBalanceSheet(year);

        assertThat(sheet.getTotalAssets()).isEqualByComparingTo("85.00");
        assertThat(sheet.getTotalLiabilities()).isEqualByComparingTo("-15.00");
        assertThat(sheet.getEquityLines()).extracting(ReportLine::getAccountName).containsExactly("Surplus for the year");
        assertBothSidesAgree(sheet);
    }

    @Test
    void moreRefundedThanSpentLowersTheExpenses() {
        post("1110", "4100", "100.00");
        post("1110", "5000", "20.00");

        ProfitAndLoss report = reports.generateProfitAndLoss(year);

        assertThat(report.getExpenseLines()).extracting(ReportLine::getAccountCode).containsExactly("5000");
        assertThat(report.getTotalExpense()).isEqualByComparingTo("-20.00");
        assertThat(report.getNetProfit()).isEqualByComparingTo("120.00");
        assertBothSidesAgree(reports.generateBalanceSheet(year));
    }

    @Test
    void moreIncomeGivenBackThanReceivedLowersTheIncome() {
        post("4100", "1110", "40.00");

        ProfitAndLoss report = reports.generateProfitAndLoss(year);

        assertThat(report.getTotalIncome()).isEqualByComparingTo("-40.00");
        assertThat(report.getNetProfit()).isEqualByComparingTo("-40.00");
        assertBothSidesAgree(reports.generateBalanceSheet(year));
    }

    @Test
    void theNextYearStartsWithTheSurplusInEquityAndNoneOfItsOwn() {
        post("1110", "4100", "100.00");
        post("5000", "1110", "30.00");
        em.flush();
        years.closeFiscalYearAndRollover(year, 5L);
        em.flush();

        BalanceSheet sheet = reports.generateBalanceSheet(currentYear());

        assertThat(sheet.getTotalAssets()).isEqualByComparingTo("70.00");
        assertThat(sheet.getTotalEquity()).isEqualByComparingTo("70.00");
        assertThat(sheet.getSurplusForYear()).isEqualByComparingTo("0");
        assertBothSidesAgree(sheet);
    }

    private static void assertBothSidesAgree(BalanceSheet sheet) {
        assertThat(sheet.getTotalLiabilities().add(sheet.getTotalEquity())).isEqualByComparingTo(sheet.getTotalAssets());
    }

    private Long currentYear() {
        return yearRepository.findByIsCurrentTrueAndCommunityId(society).orElseThrow().getId();
    }

    private void post(String debit, String credit, String amount) {
        engine.createAndPostJournalEntry(JournalEntryRequest.builder().communityId(society).entryDate(LocalDate.now())
                .narration("Test").sourceModule(SourceModule.EXPENSE)
                .lines(List.of(
                        JournalEntryRequest.LineRequest.builder().accountCode(debit).debitAmount(new BigDecimal(amount)).build(),
                        JournalEntryRequest.LineRequest.builder().accountCode(credit).creditAmount(new BigDecimal(amount)).build()))
                .build());
    }
}
