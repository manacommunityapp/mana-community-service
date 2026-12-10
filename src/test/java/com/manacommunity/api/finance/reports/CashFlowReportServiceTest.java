package com.manacommunity.api.finance.reports;

import com.manacommunity.api.finance.entity.ChartOfAccount;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.repository.ChartOfAccountRepository;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CashFlowReportServiceTest {

    private static final LocalDate FROM = LocalDate.of(2026, 12, 1);
    private static final LocalDate TO = LocalDate.of(2026, 12, 31);

    private final GeneralLedgerEntryRepository ledger = mock(GeneralLedgerEntryRepository.class);
    private final ChartOfAccountRepository accounts = mock(ChartOfAccountRepository.class);
    private final CashFlowReportService service = new CashFlowReportService(ledger, accounts);
    private long ids;

    @BeforeEach
    void chart() {
        when(accounts.findByCommunityIdOrderByCode(7L)).thenReturn(List.of(
                account("1010", ChartOfAccount.AccountType.ASSET),
                account("1500", ChartOfAccount.AccountType.ASSET),
                account("3000", ChartOfAccount.AccountType.EQUITY_RESERVE),
                account("4000", ChartOfAccount.AccountType.INCOME),
                account("5000", ChartOfAccount.AccountType.EXPENSE)));
    }

    @Test
    void explainsEachMovementOfCashByTheOtherSideOfItsVoucher() {
        when(ledger.findByCommunityIdOrderByEntryDateDesc(7L)).thenReturn(List.of(
                // before the period: only sets the opening balance
                line("V0", FROM.minusDays(1), "1010", "Bank", "1000", null),
                line("V0", FROM.minusDays(1), "4000", "Maintenance", null, "1000"),
                // maintenance received
                line("V1", FROM, "1010", "Bank", "500", null),
                line("V1", FROM, "4000", "Maintenance", null, "500"),
                // a repair paid
                line("V2", FROM, "5000", "Repairs", "200", null),
                line("V2", FROM, "1010", "Bank", null, "200"),
                // a fixed deposit made, and money added to the corpus fund
                line("V3", FROM, "1500", "Fixed deposit", "300", null),
                line("V3", FROM, "1010", "Bank", null, "300"),
                line("V4", FROM, "1010", "Bank", "50", null),
                line("V4", FROM, "3000", "Corpus fund", null, "50"),
                // cash taken from the bank is not income or spending
                line("V5", FROM, "1000", "Cash", "100", null),
                line("V5", FROM, "1010", "Bank", null, "100"),
                // after the period
                line("V6", TO.plusDays(1), "1010", "Bank", "999", null)));

        CashFlowReportService.Report report = service.report(7L, FROM, TO);

        assertThat(report.opening()).isEqualByComparingTo("1000");
        assertThat(report.netChange()).isEqualByComparingTo("50");
        assertThat(report.closing()).isEqualByComparingTo("1050");
        assertThat(report.sections()).extracting(CashFlowReportService.Section::name)
                .containsExactly("Day to day running", "Deposits and assets", "Funds and loans");
        assertThat(report.sections().get(0).total()).isEqualByComparingTo("300");
        assertThat(report.sections().get(1).total()).isEqualByComparingTo("-300");
        assertThat(report.sections().get(2).total()).isEqualByComparingTo("50");
    }

    @Test
    void aOneSidedEntryIsShownSoTheTotalsStillAgree() {
        when(ledger.findByCommunityIdOrderByEntryDateDesc(7L)).thenReturn(List.of(
                line("V1", FROM, "1010", "Bank", "75", null)));

        CashFlowReportService.Report report = service.report(7L, FROM, TO);

        assertThat(report.sections()).singleElement()
                .satisfies(s -> assertThat(s.name()).isEqualTo("Not matched to an account"));
        assertThat(report.closing()).isEqualByComparingTo("75");
    }

    private static ChartOfAccount account(String code, ChartOfAccount.AccountType type) {
        return ChartOfAccount.builder().code(code).type(type).build();
    }

    private GeneralLedgerEntry line(String voucher, LocalDate date, String code, String name, String debit, String credit) {
        return GeneralLedgerEntry.builder().id(++ids).voucherNumber(voucher).entryDate(date).accountCode(code)
                .accountName(name)
                .debit(debit == null ? BigDecimal.ZERO : new BigDecimal(debit))
                .credit(credit == null ? BigDecimal.ZERO : new BigDecimal(credit))
                .build();
    }
}
