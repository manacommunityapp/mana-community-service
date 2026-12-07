package com.manacommunity.api.finance.office;

import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CashCountServiceTest {

    CashCountRepository counts = mock(CashCountRepository.class);
    AccountRepository accounts = mock(AccountRepository.class);
    CashCountService service = new CashCountService(counts, accounts);
    AppUser office;
    LocalDateTime now = LocalDateTime.of(2026, 12, 7, 18, 0);

    Account account(String name, boolean bank, String balance, Long community) {
        return Account.builder().name(name).accountType(AccountType.ASSET).isBankAccount(bank).isActive(true)
                .currentBalance(new BigDecimal(balance)).communityId(community).build();
    }

    @BeforeEach
    void setUp() {
        office = mock(AppUser.class);
        when(office.hasRole("ACCOUNTANT")).thenReturn(true);
        when(office.getFullName()).thenReturn("Asha");
        when(office.getCommunity()).thenReturn(Community.builder().id(5L).build());
        when(accounts.findByIsActiveTrue()).thenReturn(List.of(
                account("Cash in hand", false, "12000", null),
                account("Petty cash", false, "800", 5L),
                account("HDFC bank", true, "900000", 5L),
                account("Other society cash", false, "5000", 99L)));
        when(counts.save(any(CashCount.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void theBookBalanceIsOnlyThisSocietysCashAccounts() {
        assertThat(service.bookBalance(5L)).isEqualByComparingTo("12800");
    }

    @Test
    void aMatchingCountNeedsNoNote() {
        CashCount saved = service.record(office, new BigDecimal("12800"), null, now);
        assertThat(saved.getDifference()).isEqualByComparingTo("0");
        assertThat(saved.getCountedBy()).isEqualTo("Asha");
    }

    @Test
    void aShortOrExtraCountMustSayWhy() {
        assertThatThrownBy(() -> service.record(office, new BigDecimal("12500"), " ", now))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("300").hasMessageContaining("short");
        CashCount saved = service.record(office, new BigDecimal("12500"), "Paid the plumber, bill pending", now);
        assertThat(saved.getDifference()).isEqualByComparingTo("-300");
        assertThat(saved.getBookBalance()).isEqualByComparingTo("12800");
        assertThatThrownBy(() -> service.record(office, new BigDecimal("-1"), "x", now)).isInstanceOf(InvalidInputException.class);
    }
}
