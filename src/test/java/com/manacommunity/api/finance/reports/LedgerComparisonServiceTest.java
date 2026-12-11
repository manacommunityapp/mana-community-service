package com.manacommunity.api.finance.reports;

import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.entity.ChartOfAccount;
import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.repository.ChartOfAccountRepository;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LedgerComparisonServiceTest {

    private static final LocalDate FROM = LocalDate.of(2026, 4, 1);
    private static final LocalDate TO = LocalDate.of(2026, 12, 10);

    private final GeneralLedgerEntryRepository oldLedger = mock(GeneralLedgerEntryRepository.class);
    private final ChartOfAccountRepository oldAccounts = mock(ChartOfAccountRepository.class);
    private final NewLedgerTotalsRepository newLedger = mock(NewLedgerTotalsRepository.class);
    private final LedgerComparisonService service = new LedgerComparisonService(oldLedger, oldAccounts, newLedger);

    @Test
    void putsTheSameAccountSideBySideAndShowsWhatOnlyOneLedgerHas() {
        when(oldAccounts.findByCommunityIdOrderByCode(7L)).thenReturn(List.of(
                ChartOfAccount.builder().code("4000").type(ChartOfAccount.AccountType.INCOME).build()));
        when(oldLedger.findByCommunityIdOrderByEntryDateDesc(7L)).thenReturn(List.of(
                oldLine("4000", "Maintenance", FROM, "0", "1000"),
                oldLine("4000", "Maintenance", FROM.minusDays(1), "0", "9999")));
        when(newLedger.totalsByAccount(7L, FROM, TO)).thenReturn(List.of(
                new Object[]{"4000", "Maintenance income", "INCOME", BigDecimal.ZERO, new BigDecimal("1200"), 3L},
                new Object[]{"5100", "Petty expenses", "EXPENSE", new BigDecimal("300"), BigDecimal.ZERO, 1L}));

        LedgerComparisonService.Report report = service.report(user("TREASURER"), FROM, TO);

        assertThat(report.oldLines()).isEqualTo(1);
        assertThat(report.newLines()).isEqualTo(4);
        assertThat(report.kinds()).extracting(LedgerComparisonService.Kind::kind).containsExactly("Income", "Expense");
        LedgerComparisonService.Account maintenance = report.kinds().get(0).accounts().get(0);
        assertThat(maintenance.oldAmount()).isEqualByComparingTo("1000");
        assertThat(maintenance.newAmount()).isEqualByComparingTo("1200");
        assertThat(maintenance.difference()).isEqualByComparingTo("200");
        // money the statements never saw
        LedgerComparisonService.Account petty = report.kinds().get(1).accounts().get(0);
        assertThat(petty.oldAmount()).isEqualByComparingTo("0");
        assertThat(petty.newAmount()).isEqualByComparingTo("300");
        assertThat(report.linesWithNoSociety()).isNull();
    }

    @Test
    void withNoDatesItCoversTheFinancialYearSoFar() {
        assertThat(service.report(user("ADMIN"), null, LocalDate.of(2027, 2, 1)).from())
                .isEqualTo(LocalDate.of(2026, 4, 1));
    }

    @Test
    void residentsCannotSeeIt() {
        assertThatThrownBy(() -> service.report(user("RESIDENT"), FROM, TO))
                .isInstanceOf(UnauthorizedActionException.class);
    }

    private static GeneralLedgerEntry oldLine(String code, String name, LocalDate date, String debit, String credit) {
        return GeneralLedgerEntry.builder().accountCode(code).accountName(name).entryDate(date)
                .debit(new BigDecimal(debit)).credit(new BigDecimal(credit)).build();
    }

    private static AppUser user(String role) {
        AppUser user = new AppUser();
        user.setRole(role);
        Community community = new Community();
        community.setId(7L);
        user.setCommunity(community);
        return user;
    }
}
