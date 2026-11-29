package com.manacommunity.api.cfbos.accounting.service;

import com.manacommunity.api.cfbos.accounting.dto.TrialBalanceDto;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates trial balance, profit-and-loss, and balance-sheet reports
 * from the chart of accounts' current running balances for a fiscal year.
 */
@Service
@RequiredArgsConstructor
public class FinancialReportService {

    // ---- Report DTOs ---- //

    @Data @Builder
    public static class ProfitAndLoss {
        private String fiscalYearName;
        private LocalDate generatedAt;
        private List<ReportLine> incomeLines;
        private List<ReportLine> expenseLines;
        private BigDecimal totalIncome;
        private BigDecimal totalExpense;
        private BigDecimal netProfit;
    }

    @Data @Builder
    public static class BalanceSheet {
        private String fiscalYearName;
        private LocalDate generatedAt;
        private List<ReportLine> assetLines;
        private List<ReportLine> liabilityLines;
        private List<ReportLine> equityLines;
        private BigDecimal totalAssets;
        private BigDecimal totalLiabilities;
        private BigDecimal totalEquity;
    }

    @Data @Builder
    public static class ReportLine {
        private String accountCode;
        private String accountName;
        private BigDecimal balance;
    }

    // ---- Dependencies ---- //

    private final AccountRepository accountRepository;
    private final FiscalYearRepository fiscalYearRepository;
    private final TrialBalanceService trialBalanceService;

    // ---- Public API ---- //

    @Transactional(readOnly = true)
    public TrialBalanceDto generateTrialBalance(Long fiscalYearId) {
        return trialBalanceService.generate(fiscalYearId);
    }

    @Transactional(readOnly = true)
    public ProfitAndLoss generateProfitAndLoss(Long fiscalYearId) {
        FiscalYear fy = getOrThrow(fiscalYearId);
        List<Account> accounts = accountRepository.findByIsActiveTrue();

        List<ReportLine> incomeLines  = new ArrayList<>();
        List<ReportLine> expenseLines = new ArrayList<>();
        BigDecimal totalIncome  = BigDecimal.ZERO;
        BigDecimal totalExpense = BigDecimal.ZERO;

        for (Account account : accounts) {
            BigDecimal bal = account.getCurrentBalance();
            if (bal.compareTo(BigDecimal.ZERO) == 0) continue;

            if (account.getAccountType() == AccountType.INCOME) {
                // Credit-normal: positive balance = income
                BigDecimal incomeAmt = bal.compareTo(BigDecimal.ZERO) > 0 ? bal : BigDecimal.ZERO;
                if (incomeAmt.compareTo(BigDecimal.ZERO) > 0) {
                    incomeLines.add(line(account, incomeAmt));
                    totalIncome = totalIncome.add(incomeAmt);
                }
            } else if (account.getAccountType() == AccountType.EXPENSE) {
                // Debit-normal: positive balance = expense
                BigDecimal expenseAmt = bal.compareTo(BigDecimal.ZERO) > 0 ? bal : BigDecimal.ZERO;
                if (expenseAmt.compareTo(BigDecimal.ZERO) > 0) {
                    expenseLines.add(line(account, expenseAmt));
                    totalExpense = totalExpense.add(expenseAmt);
                }
            }
        }

        return ProfitAndLoss.builder()
                .fiscalYearName(fy.getName())
                .generatedAt(LocalDate.now())
                .incomeLines(incomeLines)
                .expenseLines(expenseLines)
                .totalIncome(totalIncome)
                .totalExpense(totalExpense)
                .netProfit(totalIncome.subtract(totalExpense))
                .build();
    }

    @Transactional(readOnly = true)
    public BalanceSheet generateBalanceSheet(Long fiscalYearId) {
        FiscalYear fy = getOrThrow(fiscalYearId);
        List<Account> accounts = accountRepository.findByIsActiveTrue();

        List<ReportLine> assetLines     = new ArrayList<>();
        List<ReportLine> liabilityLines = new ArrayList<>();
        List<ReportLine> equityLines    = new ArrayList<>();
        BigDecimal totalAssets      = BigDecimal.ZERO;
        BigDecimal totalLiabilities = BigDecimal.ZERO;
        BigDecimal totalEquity      = BigDecimal.ZERO;

        for (Account account : accounts) {
            BigDecimal bal = account.getCurrentBalance();
            if (bal.compareTo(BigDecimal.ZERO) == 0) continue;

            switch (account.getAccountType()) {
                case ASSET -> {
                    BigDecimal amt = bal.abs();
                    assetLines.add(line(account, amt));
                    totalAssets = totalAssets.add(amt);
                }
                case LIABILITY -> {
                    BigDecimal amt = bal.abs();
                    liabilityLines.add(line(account, amt));
                    totalLiabilities = totalLiabilities.add(amt);
                }
                case EQUITY -> {
                    BigDecimal amt = bal.abs();
                    equityLines.add(line(account, amt));
                    totalEquity = totalEquity.add(amt);
                }
                default -> { /* INCOME/EXPENSE belong in P&L, not balance sheet */ }
            }
        }

        return BalanceSheet.builder()
                .fiscalYearName(fy.getName())
                .generatedAt(LocalDate.now())
                .assetLines(assetLines)
                .liabilityLines(liabilityLines)
                .equityLines(equityLines)
                .totalAssets(totalAssets)
                .totalLiabilities(totalLiabilities)
                .totalEquity(totalEquity)
                .build();
    }

    // ---- helpers ---- //

    private FiscalYear getOrThrow(Long id) {
        return fiscalYearRepository.findById(id)
                .orElseThrow(() -> new CfbosResourceNotFoundException("FiscalYear", id));
    }

    private static ReportLine line(Account account, BigDecimal balance) {
        return ReportLine.builder()
                .accountCode(account.getCode())
                .accountName(account.getName())
                .balance(balance)
                .build();
    }
}
