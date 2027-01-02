package com.manacommunity.api.cfbos.accounting.service;

import com.manacommunity.api.cfbos.accounting.dto.TrialBalanceDto;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import com.manacommunity.api.cfbos.accounting.entity.JournalLine;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.accounting.repository.JournalLineRepository;
import com.manacommunity.api.cfbos.accounting.repository.YearOpeningBalanceRepository;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import com.manacommunity.api.security.AccessRules;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class TrialBalanceService {

    private final AccountRepository accountRepository;
    private final FiscalYearRepository fiscalYearRepository;

    @Autowired(required = false)
    private JournalLineRepository journalLineRepository;

    @Autowired(required = false)
    private YearOpeningBalanceRepository yearOpeningBalanceRepository;

    /**
     * Generates a fiscal-year and community-scoped Trial Balance from posted {@link JournalLine}
     * movements combined with each balance-sheet account's opening balance.
     */
    @Transactional(readOnly = true)
    public TrialBalanceDto generate(Long fiscalYearId) {
        FiscalYear fy = fiscalYearRepository.findById(fiscalYearId)
                .filter(year -> AccessRules.isCallersSociety(year.getCommunityId()))
                .orElseThrow(() -> new CfbosResourceNotFoundException("FiscalYear", fiscalYearId));

        Long commId = fy.getCommunityId();
        List<Account> accounts = commId != null
                ? accountRepository.findByCommunityIdAndIsActiveTrue(commId)
                : accountRepository.findByIsActiveTrue();
        if (commId != null && accounts.isEmpty()) {
            accounts = accountRepository.findByIsActiveTrue().stream()
                    .filter(a -> a.getCommunityId() == null || commId.equals(a.getCommunityId()))
                    .toList();
        }

        Map<Long, BigDecimal[]> movements = new HashMap<>();
        if (journalLineRepository != null) {
            List<JournalLine> postedLines = journalLineRepository.findPostedLinesForFiscalYear(
                    fy.getId(), commId);
            for (JournalLine jl : postedLines) {
                if (jl.getAccount() == null || jl.getAccount().getId() == null) continue;
                BigDecimal[] pair = movements.computeIfAbsent(
                        jl.getAccount().getId(), k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
                if (jl.getDebitAmount() != null) pair[0] = pair[0].add(jl.getDebitAmount());
                if (jl.getCreditAmount() != null) pair[1] = pair[1].add(jl.getCreditAmount());
            }
        }

        Map<Long, BigDecimal> openings = openingsOfClosedYear(fy);
        List<TrialBalanceDto.TrialBalanceLine> lines = new ArrayList<>();
        BigDecimal totalDebit = BigDecimal.ZERO;
        BigDecimal totalCredit = BigDecimal.ZERO;

        for (Account account : accounts) {
            BigDecimal[] drCr = movements.getOrDefault(account.getId(), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            BigDecimal opening = (account.getAccountType() == AccountType.INCOME || account.getAccountType() == AccountType.EXPENSE)
                    ? BigDecimal.ZERO
                    : openings != null ? openings.getOrDefault(account.getId(), BigDecimal.ZERO)
                    : (account.getOpeningBalance() != null ? account.getOpeningBalance() : BigDecimal.ZERO);

            BigDecimal balance;
            if (account.getAccountType() == AccountType.ASSET
                    || account.getAccountType() == AccountType.EXPENSE) {
                balance = opening.add(drCr[0]).subtract(drCr[1]);
            } else {
                balance = opening.add(drCr[1]).subtract(drCr[0]);
            }
            if (balance.compareTo(BigDecimal.ZERO) == 0) continue;

            BigDecimal debitBal = BigDecimal.ZERO;
            BigDecimal creditBal = BigDecimal.ZERO;

            if (account.getAccountType() == AccountType.ASSET
                    || account.getAccountType() == AccountType.EXPENSE) {
                if (balance.compareTo(BigDecimal.ZERO) > 0) debitBal = balance;
                else creditBal = balance.negate();
            } else {
                if (balance.compareTo(BigDecimal.ZERO) > 0) creditBal = balance;
                else debitBal = balance.negate();
            }

            lines.add(TrialBalanceDto.TrialBalanceLine.builder()
                    .accountId(account.getId())
                    .accountCode(account.getCode())
                    .accountName(account.getName())
                    .accountType(account.getAccountType().name())
                    .debitBalance(debitBal)
                    .creditBalance(creditBal)
                    .build());

            totalDebit = totalDebit.add(debitBal);
            totalCredit = totalCredit.add(creditBal);
        }

        return TrialBalanceDto.builder()
                .fiscalYearName(fy.getName())
                .generatedAt(LocalDate.now())
                .totalDebit(totalDebit)
                .totalCredit(totalCredit)
                .lines(lines)
                .build();
    }

    /** Null for an open year, and for one closed before its opening balances were kept: those use the account's own. */
    private Map<Long, BigDecimal> openingsOfClosedYear(FiscalYear year) {
        if (yearOpeningBalanceRepository == null || !"CLOSED".equalsIgnoreCase(year.getStatus())) return null;
        Map<Long, BigDecimal> openings = new HashMap<>();
        yearOpeningBalanceRepository.findByFiscalYearId(year.getId())
                .forEach(opening -> openings.put(opening.getAccountId(), opening.getAmount()));
        return openings.isEmpty() ? null : openings;
    }
}
