package com.manacommunity.api.finance.office;

import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LedgerEntriesServiceTest {

    AccountRepository accounts = mock(AccountRepository.class);
    AccountingEngine engine = mock(AccountingEngine.class);
    LedgerEntriesService service = new LedgerEntriesService(accounts, engine);
    LocalDate today = LocalDate.of(2026, 12, 7);
    AppUser office;

    Account account(String code, String name, AccountType type, boolean bank, Long community) {
        Account a = Account.builder().code(code).name(name).accountType(type).isBankAccount(bank).isActive(true).communityId(community).build();
        when(accounts.findByCommunityIdAndCode(5L, code)).thenReturn(community != null && community == 5L ? Optional.of(a) : Optional.empty());
        when(accounts.findByCommunityIdIsNullAndCode(code)).thenReturn(community == null ? Optional.of(a) : Optional.empty());
        return a;
    }

    @BeforeEach
    void setUp() {
        office = mock(AppUser.class);
        when(office.hasRole("ACCOUNTANT")).thenReturn(true);
        when(office.getCommunity()).thenReturn(Community.builder().id(5L).build());
        Account cash = account("1001", "Cash in hand", AccountType.ASSET, false, null);
        Account bank = account("1002", "HDFC current account", AccountType.ASSET, true, 5L);
        Account income = account("4001", "Maintenance income", AccountType.INCOME, false, null);
        Account foreign = account("1099", "Other society bank", AccountType.ASSET, true, 99L);
        when(accounts.findByIsActiveTrue()).thenReturn(List.of(cash, bank, income, foreign));
        JournalEntry entry = new JournalEntry();
        entry.setEntryNumber("JE-1");
        when(engine.createAndPostJournalEntry(any())).thenReturn(entry);
    }

    @Test
    void onlyCashAndBankAccountsOfThisSocietyAreOffered() {
        assertThat(service.cashAndBank(office)).extracting(LedgerEntriesService.AccountView::code).containsExactly("1001", "1002");
    }

    @Test
    void aTransferDebitsTheReceivingAccountAndCreditsTheSendingOne() {
        service.transfer(office, new LedgerEntriesService.Transfer("1001", "1002", new BigDecimal("5000"), "2026-12-05", null), today);
        ArgumentCaptor<JournalEntryRequest> sent = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(engine).createAndPostJournalEntry(sent.capture());
        JournalEntryRequest r = sent.getValue();
        assertThat(r.getCommunityId()).isEqualTo(5L);
        assertThat(r.getLines().get(0).getAccountCode()).isEqualTo("1002");
        assertThat(r.getLines().get(0).getDebitAmount()).isEqualByComparingTo("5000");
        assertThat(r.getLines().get(1).getAccountCode()).isEqualTo("1001");
        assertThat(r.getLines().get(1).getCreditAmount()).isEqualByComparingTo("5000");
        assertThat(r.getNarration()).contains("Cash in hand").contains("HDFC");
    }

    @Test
    void badTransfersAreRefusedBeforeAnythingIsBooked() {
        assertThatThrownBy(() -> service.transfer(office, new LedgerEntriesService.Transfer("1001", "1001", BigDecimal.TEN, null, null), today))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("two different");
        assertThatThrownBy(() -> service.transfer(office, new LedgerEntriesService.Transfer("1001", "4001", BigDecimal.TEN, null, null), today))
                .hasMessageContaining("cash and bank");
        assertThatThrownBy(() -> service.transfer(office, new LedgerEntriesService.Transfer("1001", "1002", BigDecimal.ZERO, null, null), today))
                .hasMessageContaining("more than zero");
        assertThatThrownBy(() -> service.transfer(office, new LedgerEntriesService.Transfer("1001", "1002", BigDecimal.TEN, "2026-12-09", null), today))
                .hasMessageContaining("future");
        assertThatThrownBy(() -> service.transfer(office, new LedgerEntriesService.Transfer("1001", "1099", BigDecimal.TEN, null, null), today))
                .hasMessageContaining("No account");
        verify(engine, never()).createAndPostJournalEntry(any());
    }

    @Test
    void aBulkCheckBooksNothingAndTellsYouWhichRowsAreWrong() {
        List<LedgerEntriesService.Row> rows = List.of(
                new LedgerEntriesService.Row("2026-12-01", "1001", "4001", new BigDecimal("300"), "Hall rent"),
                new LedgerEntriesService.Row("2026-12-02", "1001", "9999", new BigDecimal("100"), null),
                new LedgerEntriesService.Row("2026-12-03", "1002", "4001", BigDecimal.ZERO, null));
        LedgerEntriesService.BulkResult result = service.bulk(office, rows, false, today);
        assertThat(result.committed()).isFalse();
        assertThat(result.failed()).isEqualTo(2);
        assertThat(result.results().get(0).error()).isNull();
        assertThat(result.results().get(1).error()).contains("9999");
        assertThat(result.results().get(2).error()).contains("more than zero");
        verify(engine, never()).createAndPostJournalEntry(any());
    }

    @Test
    void aCleanBulkUploadBooksEveryRowOrNone() {
        List<LedgerEntriesService.Row> rows = List.of(
                new LedgerEntriesService.Row("2026-12-01", "1001", "4001", new BigDecimal("300"), "Hall rent"),
                new LedgerEntriesService.Row("2026-12-02", "1002", "4001", new BigDecimal("700"), null));
        assertThat(service.bulk(office, rows, false, today).committed()).isFalse();
        verify(engine, never()).createAndPostJournalEntry(any());

        LedgerEntriesService.BulkResult booked = service.bulk(office, rows, true, today);
        assertThat(booked.committed()).isTrue();
        verify(engine, times(2)).createAndPostJournalEntry(any());

        List<LedgerEntriesService.Row> withBad = List.of(rows.get(0),
                new LedgerEntriesService.Row("2026-12-02", "1002", "4001", new BigDecimal("-5"), null));
        assertThat(service.bulk(office, withBad, true, today).committed()).isFalse();
        verify(engine, times(2)).createAndPostJournalEntry(any());
    }

    @Test
    void anEmptyOrOversizedUploadIsRefused() {
        assertThatThrownBy(() -> service.bulk(office, List.of(), true, today)).hasMessageContaining("no rows");
        List<LedgerEntriesService.Row> many = java.util.Collections.nCopies(501,
                new LedgerEntriesService.Row("2026-12-01", "1001", "4001", BigDecimal.ONE, null));
        assertThatThrownBy(() -> service.bulk(office, many, false, today)).hasMessageContaining("at most 500");
    }
}
