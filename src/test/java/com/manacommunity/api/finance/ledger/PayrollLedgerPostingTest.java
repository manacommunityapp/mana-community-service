package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PayrollAmounts;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.dto.JournalEntryRequest;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PayrollLedgerPostingTest {

    @Mock private AccountingEngine accountingEngine;
    @Mock private AccountRepository accountRepository;
    @InjectMocks private CanonicalLedgerPostingService service;

    private void accounts(Long communityId, String... codes) {
        for (String code : codes) {
            lenient().when(accountRepository.findByCommunityIdAndCode(communityId, code))
                    .thenReturn(Optional.of(Account.builder().code(code).communityId(communityId).build()));
        }
    }

    // Two staff: gross 37,000; employee PF 3,240 + ESI 165; employer PF 3,240 + ESI 715; PT 400; TDS 1,000;
    // reimbursements 1,200. Net = 37,000 - 4,805 + 1,200 = 33,395.
    private static final PayrollAmounts RUN = new PayrollAmounts(
            bd("37000"), bd("3240"), bd("715"), bd("3240"), bd("165"), bd("400"), bd("1000"), bd("33395"), bd("1200"));

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    private JournalEntryRequest post(PostingType type, BigDecimal base) {
        when(accountingEngine.createAndPostJournalEntry(any())).thenReturn(JournalEntry.builder().id(1L).entryNumber("JE-1").build());
        service.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                .communityId(5L).sourceModule(SourceModule.PAYROLL).sourceDocumentType("HR_PAYROLL_ACCRUAL")
                .sourceDocumentId(55L).postingType(type).baseAmount(base).payroll(RUN)
                .entryDate(LocalDate.of(2026, 12, 31)).narration("Payroll for December 2026").build());
        ArgumentCaptor<JournalEntryRequest> cap = ArgumentCaptor.forClass(JournalEntryRequest.class);
        verify(accountingEngine).createAndPostJournalEntry(cap.capture());
        return cap.getValue();
    }

    private static Map<String, BigDecimal> debits(JournalEntryRequest r) {
        return r.getLines().stream().filter(l -> l.getDebitAmount() != null && l.getDebitAmount().signum() > 0)
                .collect(Collectors.toMap(JournalEntryRequest.LineRequest::getAccountCode,
                        JournalEntryRequest.LineRequest::getDebitAmount, BigDecimal::add));
    }

    private static Map<String, BigDecimal> credits(JournalEntryRequest r) {
        return r.getLines().stream().filter(l -> l.getCreditAmount() != null && l.getCreditAmount().signum() > 0)
                .collect(Collectors.toMap(JournalEntryRequest.LineRequest::getAccountCode,
                        JournalEntryRequest.LineRequest::getCreditAmount, BigDecimal::add));
    }

    private static BigDecimal sum(Map<String, BigDecimal> m) {
        return m.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    @DisplayName("Accrual: salary cost to wages, net pay and each statutory amount to its own payable")
    void accrual() {
        accounts(5L, "5100", "2200", "2140", "2150", "2160", "2130");
        JournalEntryRequest r = post(PostingType.PAYROLL_ACCRUED, RUN.salaryCost());

        assertThat(r.getSourceModule()).isEqualTo(SourceModule.PAYROLL);
        assertThat(debits(r)).containsOnlyKeys("5100");
        assertThat(debits(r).get("5100")).isEqualByComparingTo("40955"); // 37,000 + 3,240 + 715
        Map<String, BigDecimal> c = credits(r);
        assertThat(c.get("2200")).isEqualByComparingTo("32195"); // net 33,395 less reimbursements 1,200
        assertThat(c.get("2140")).isEqualByComparingTo("6480");
        assertThat(c.get("2150")).isEqualByComparingTo("880");
        assertThat(c.get("2160")).isEqualByComparingTo("400");
        assertThat(c.get("2130")).isEqualByComparingTo("1000");
        assertThat(sum(c)).isEqualByComparingTo(sum(debits(r)));
    }

    @Test
    @DisplayName("Accrual still balances when only the basic chart exists (payables fall back to AP)")
    void accrualFallback() {
        accounts(5L, "5000", "2000");
        JournalEntryRequest r = post(PostingType.PAYROLL_ACCRUED, RUN.salaryCost());
        assertThat(debits(r)).containsOnlyKeys("5000");
        assertThat(credits(r)).containsOnlyKeys("2000");
        assertThat(sum(credits(r))).isEqualByComparingTo(sum(debits(r)));
    }

    @Test
    @DisplayName("Payment: clears salaries payable and the reimbursements in AP against the bank")
    void payment() {
        accounts(5L, "2200", "2000", "1110");
        JournalEntryRequest r = post(PostingType.PAYROLL_PAID, RUN.netPay());
        Map<String, BigDecimal> d = debits(r);
        assertThat(d.get("2200")).isEqualByComparingTo("32195");
        assertThat(d.get("2000")).isEqualByComparingTo("1200");
        assertThat(credits(r)).containsOnlyKeys("1110");
        assertThat(credits(r).get("1110")).isEqualByComparingTo("33395");
        List<JournalEntryRequest.LineRequest> lines = r.getLines();
        assertThat(lines).hasSize(3);
    }
}
