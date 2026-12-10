package com.manacommunity.api.finance.posting;

import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.JournalEntryRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.office.FixedDeposit;
import com.manacommunity.api.finance.office.PettyCashEntry;
import com.manacommunity.api.finance.office.SocietyDeposit;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegisterPostingServiceTest {

    private static final long SOCIETY = 7L;
    private static final LocalDate STARTED = LocalDate.of(2026, 12, 1);

    private final PostingAccountsRepository settings = mock(PostingAccountsRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final JournalEntryRepository journal = mock(JournalEntryRepository.class);
    private final AccountingEngine engine = mock(AccountingEngine.class);
    private final RegisterPostingService service = new RegisterPostingService(settings, accounts, journal, engine);

    private PostingAccounts chosen;

    @BeforeEach
    void setUp() {
        chosen = PostingAccounts.builder().communityId(SOCIETY).enabled(true).postsFrom(STARTED)
                .bankCode("BANK").pettyCashCode("CASH").pettyExpenseCode("SUNDRY").depositsHeldCode("HELD")
                .depositIncomeCode("KEPT").fixedDepositCode("FD").interestIncomeCode("INTEREST").build();
        when(settings.findById(SOCIETY)).thenReturn(Optional.of(chosen));
    }

    @Test
    void aCashBoxPaymentIsAnExpensePaidFromTheBox() {
        service.cashRecorded(cash(PettyCashEntry.Kind.PAYMENT, STARTED));

        assertThat(postedLines()).isEqualTo("SUNDRY 500/0, CASH 0/500");
    }

    @Test
    void cashPutInTheBoxComesFromTheBank() {
        service.cashRecorded(cash(PettyCashEntry.Kind.RECEIPT, STARTED));

        assertThat(postedLines()).isEqualTo("CASH 500/0, BANK 0/500");
    }

    @Test
    void nothingIsPostedWhenSwitchedOffOrDatedBeforeItStarted() {
        service.cashRecorded(cash(PettyCashEntry.Kind.PAYMENT, STARTED.minusDays(1)));
        chosen.setEnabled(false);
        service.cashRecorded(cash(PettyCashEntry.Kind.PAYMENT, STARTED));

        verify(engine, never()).createAndPostJournalEntry(any());
    }

    @Test
    void aRefundSplitsTheDepositBetweenTheResidentAndIncome() {
        wasPosted(RegisterPostingService.DEPOSIT, 3L);

        service.depositRefunded(SocietyDeposit.builder().id(3L).communityId(SOCIETY).flatNumber("A-101")
                .amount(new BigDecimal("10000")).refundedAmount(new BigDecimal("8500"))
                .deductions(new BigDecimal("1500")).refundedOn(STARTED).build());

        assertThat(postedLines()).isEqualTo("HELD 10000/0, BANK 0/8500, KEPT 0/1500");
    }

    @Test
    void refundingADepositThatWasNeverPostedPostsNothing() {
        service.depositRefunded(SocietyDeposit.builder().id(4L).communityId(SOCIETY).build());

        verify(engine, never()).createAndPostJournalEntry(any());
    }

    @Test
    void closingAFixedDepositBooksTheInterest() {
        wasPosted(RegisterPostingService.FD, 5L);

        service.fixedDepositClosed(fixedDeposit("107000"));

        assertThat(postedLines()).isEqualTo("BANK 107000/0, FD 0/100000, INTEREST 0/7000");
    }

    @Test
    void aFixedDepositClosedForLessThanWasPutInReducesInterestIncome() {
        wasPosted(RegisterPostingService.FD, 5L);

        service.fixedDepositClosed(fixedDeposit("99000"));

        assertThat(postedLines()).isEqualTo("BANK 99000/0, FD 0/100000, INTEREST 1000/0");
    }

    @Test
    void switchingOnNeedsEveryAccountToBeOfTheRightKind() {
        when(accounts.findByCommunityIdAndCode(SOCIETY, "BANK")).thenReturn(Optional.of(
                Account.builder().code("BANK").accountType(AccountType.INCOME).isActive(true).build()));
        AppUser office = new AppUser();
        office.setRole("ADMIN");
        Community community = new Community();
        community.setId(SOCIETY);
        office.setCommunity(community);

        assertThatThrownBy(() -> service.save(office,
                new RegisterPostingService.Input(true, "BANK", "CASH", "SUNDRY", "HELD", "KEPT", "FD", "INTEREST"), STARTED))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("bank account");
    }

    private static PettyCashEntry cash(PettyCashEntry.Kind kind, LocalDate date) {
        return PettyCashEntry.builder().id(1L).communityId(SOCIETY).kind(kind).entryDate(date)
                .amount(new BigDecimal("500")).description("Stationery").build();
    }

    private static FixedDeposit fixedDeposit(String received) {
        return FixedDeposit.builder().id(5L).communityId(SOCIETY).bankName("SBI")
                .principal(new BigDecimal("100000")).closedAmount(new BigDecimal(received)).closedOn(STARTED).build();
    }

    private void wasPosted(String type, long id) {
        when(journal.findBySourceModuleAndSourceDocumentTypeAndSourceDocumentId(SourceModule.TREASURY, type, id))
                .thenReturn(Optional.of(JournalEntry.builder().entryNumber("JE-1").build()));
    }

    /** The lines of the one entry posted, as "CODE debit/credit", and a check that it balances. */
    private String postedLines() {
        ArgumentCaptor<JournalEntryRequest> sent = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(engine).createAndPostJournalEntry(sent.capture());
        BigDecimal debits = sent.getValue().getLines().stream().map(JournalEntryRequest.LineRequest::getDebitAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = sent.getValue().getLines().stream().map(JournalEntryRequest.LineRequest::getCreditAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(debits).isEqualByComparingTo(credits);
        return sent.getValue().getLines().stream()
                .map(l -> l.getAccountCode() + " " + l.getDebitAmount().toPlainString() + "/" + l.getCreditAmount().toPlainString())
                .collect(Collectors.joining(", "));
    }
}
