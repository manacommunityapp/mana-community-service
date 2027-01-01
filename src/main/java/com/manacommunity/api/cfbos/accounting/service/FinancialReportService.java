package com.manacommunity.api.cfbos.accounting.service;

import com.manacommunity.api.cfbos.accounting.dto.TrialBalanceDto;
import com.manacommunity.api.cfbos.accounting.entity.Account;
import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import com.manacommunity.api.cfbos.accounting.enums.AccountType;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.accounting.repository.FiscalYearRepository;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import com.manacommunity.api.security.AccessRules;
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

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.cfbos.accounting.repository.JournalLineRepository journalLineRepository;

    @Data @Builder
    public static class CashBookReport {
        private String bookType;
        private String fiscalYearName;
        private LocalDate fromDate;
        private LocalDate toDate;
        private BigDecimal totalReceipts;
        private BigDecimal totalPayments;
        private BigDecimal netCashFlow;
        private List<CashBookEntry> entries;
    }

    @Data @Builder
    public static class CashBookEntry {
        private LocalDate entryDate;
        private String entryNumber;
        private String accountCode;
        private String accountName;
        private String narration;
        private BigDecimal receipt;
        private BigDecimal payment;
        private BigDecimal runningBalance;
    }

    // ---- Public API ---- //

    @Transactional(readOnly = true)
    public TrialBalanceDto generateTrialBalance(Long fiscalYearId) {
        return trialBalanceService.generate(fiscalYearId);
    }

    @Transactional(readOnly = true)
    public ProfitAndLoss generateProfitAndLoss(Long fiscalYearId) {
        TrialBalanceDto tb = trialBalanceService.generate(fiscalYearId);

        List<ReportLine> incomeLines  = new ArrayList<>();
        List<ReportLine> expenseLines = new ArrayList<>();
        BigDecimal totalIncome  = BigDecimal.ZERO;
        BigDecimal totalExpense = BigDecimal.ZERO;

        for (TrialBalanceDto.TrialBalanceLine line : tb.getLines()) {
            if (AccountType.INCOME.name().equals(line.getAccountType())) {
                BigDecimal amt = line.getCreditBalance().subtract(line.getDebitBalance());
                if (amt.compareTo(BigDecimal.ZERO) > 0) {
                    incomeLines.add(ReportLine.builder()
                            .accountCode(line.getAccountCode())
                            .accountName(line.getAccountName())
                            .balance(amt)
                            .build());
                    totalIncome = totalIncome.add(amt);
                }
            } else if (AccountType.EXPENSE.name().equals(line.getAccountType())) {
                BigDecimal amt = line.getDebitBalance().subtract(line.getCreditBalance());
                if (amt.compareTo(BigDecimal.ZERO) > 0) {
                    expenseLines.add(ReportLine.builder()
                            .accountCode(line.getAccountCode())
                            .accountName(line.getAccountName())
                            .balance(amt)
                            .build());
                    totalExpense = totalExpense.add(amt);
                }
            }
        }

        return ProfitAndLoss.builder()
                .fiscalYearName(tb.getFiscalYearName())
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
        TrialBalanceDto tb = trialBalanceService.generate(fiscalYearId);

        List<ReportLine> assetLines     = new ArrayList<>();
        List<ReportLine> liabilityLines = new ArrayList<>();
        List<ReportLine> equityLines    = new ArrayList<>();
        BigDecimal totalAssets      = BigDecimal.ZERO;
        BigDecimal totalLiabilities = BigDecimal.ZERO;
        BigDecimal totalEquity      = BigDecimal.ZERO;

        for (TrialBalanceDto.TrialBalanceLine line : tb.getLines()) {
            if (AccountType.ASSET.name().equals(line.getAccountType())) {
                BigDecimal amt = line.getDebitBalance().subtract(line.getCreditBalance()).abs();
                assetLines.add(ReportLine.builder().accountCode(line.getAccountCode())
                        .accountName(line.getAccountName()).balance(amt).build());
                totalAssets = totalAssets.add(amt);
            } else if (AccountType.LIABILITY.name().equals(line.getAccountType())) {
                BigDecimal amt = line.getCreditBalance().subtract(line.getDebitBalance()).abs();
                liabilityLines.add(ReportLine.builder().accountCode(line.getAccountCode())
                        .accountName(line.getAccountName()).balance(amt).build());
                totalLiabilities = totalLiabilities.add(amt);
            } else if (AccountType.EQUITY.name().equals(line.getAccountType())) {
                BigDecimal amt = line.getCreditBalance().subtract(line.getDebitBalance()).abs();
                equityLines.add(ReportLine.builder().accountCode(line.getAccountCode())
                        .accountName(line.getAccountName()).balance(amt).build());
                totalEquity = totalEquity.add(amt);
            }
        }

        return BalanceSheet.builder()
                .fiscalYearName(tb.getFiscalYearName())
                .generatedAt(LocalDate.now())
                .assetLines(assetLines)
                .liabilityLines(liabilityLines)
                .equityLines(equityLines)
                .totalAssets(totalAssets)
                .totalLiabilities(totalLiabilities)
                .totalEquity(totalEquity)
                .build();
    }

    @Transactional(readOnly = true)
    public CashBookReport generateCashOrBankBook(Long fiscalYearId, boolean bankOnly, LocalDate from, LocalDate to) {
        FiscalYear fy = getOrThrow(fiscalYearId);
        LocalDate start = from != null ? from : fy.getStartDate();
        LocalDate end = to != null ? to : fy.getEndDate();
        List<CashBookEntry> entries = new ArrayList<>();
        BigDecimal totalReceipts = BigDecimal.ZERO;
        BigDecimal totalPayments = BigDecimal.ZERO;
        BigDecimal running = BigDecimal.ZERO;

        if (journalLineRepository != null) {
            var lines = journalLineRepository.findPostedLinesForFiscalYear(
                    fiscalYearId, fy.getCommunityId(),
                    com.manacommunity.api.cfbos.accounting.enums.JournalEntryStatus.POSTED).stream()
                    .filter(jl -> jl.getJournalEntry() != null && jl.getJournalEntry().getEntryDate() != null
                            && !jl.getJournalEntry().getEntryDate().isBefore(start)
                            && !jl.getJournalEntry().getEntryDate().isAfter(end))
                    .filter(jl -> {
                        Account a = jl.getAccount();
                        if (a == null) return false;
                        if (bankOnly) return Boolean.TRUE.equals(a.getIsBankAccount()) || "1010".equals(a.getCode());
                        String name = a.getName() != null ? a.getName().toUpperCase() : "";
                        return "1000".equals(a.getCode()) || (!Boolean.TRUE.equals(a.getIsBankAccount()) && name.contains("CASH"));
                    })
                    .sorted(java.util.Comparator.comparing(jl -> jl.getJournalEntry().getEntryDate()))
                    .toList();

            for (var jl : lines) {
                BigDecimal dr = jl.getDebitAmount() != null ? jl.getDebitAmount() : BigDecimal.ZERO;
                BigDecimal cr = jl.getCreditAmount() != null ? jl.getCreditAmount() : BigDecimal.ZERO;
                running = running.add(dr).subtract(cr);
                totalReceipts = totalReceipts.add(dr);
                totalPayments = totalPayments.add(cr);
                entries.add(CashBookEntry.builder()
                        .entryDate(jl.getJournalEntry().getEntryDate())
                        .entryNumber(jl.getJournalEntry().getEntryNumber())
                        .accountCode(jl.getAccount().getCode())
                        .accountName(jl.getAccount().getName())
                        .narration(jl.getNarration() != null ? jl.getNarration() : jl.getJournalEntry().getNarration())
                        .receipt(dr)
                        .payment(cr)
                        .runningBalance(running)
                        .build());
            }
        }

        return CashBookReport.builder()
                .bookType(bankOnly ? "BANK_BOOK" : "CASH_BOOK")
                .fiscalYearName(fy.getName())
                .fromDate(start)
                .toDate(end)
                .totalReceipts(totalReceipts)
                .totalPayments(totalPayments)
                .netCashFlow(running)
                .entries(entries)
                .build();
    }

    // ---- helpers ---- //

    private FiscalYear getOrThrow(Long id) {
        return fiscalYearRepository.findById(id)
                .filter(year -> AccessRules.isCallersSociety(year.getCommunityId()))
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
