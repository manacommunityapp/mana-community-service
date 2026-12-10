package com.manacommunity.api.finance.budget;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.entity.SocietyExpense;
import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.finance.repository.SocietyExpenseRepository;
import com.manacommunity.api.model.BudgetAllocation;
import com.manacommunity.api.model.ExpenseCategory;
import com.manacommunity.api.repository.BudgetAllocationRepository;
import com.manacommunity.api.service.BudgetService;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What was budgeted for a financial year (April to March) against what was spent in it.
 * Spending is the expenses that have been approved or paid, counted by the date they were raised.
 */
@Service
@RequiredArgsConstructor
public class BudgetVarianceService {

    private static final Pattern YEAR = Pattern.compile("^(20\\d{2})-(\\d{2})$");

    private final BudgetAllocationRepository budgets;
    private final SocietyExpenseRepository expenses;

    /** {@code percentUsed} is null where nothing was budgeted. */
    public record Line(String category, BigDecimal budget, BigDecimal spent, BigDecimal left, Integer percentUsed) {
    }

    public record Report(String financialYear, LocalDate from, LocalDate to, BigDecimal budget, BigDecimal spent,
                         BigDecimal left, List<Line> lines) {
    }

    @Transactional(readOnly = true)
    public Report report(AppUser office, String financialYear) {
        Long communityId = FinanceOffice.require(office);
        String year = financialYear == null || financialYear.isBlank()
                ? BudgetService.currentFinancialYearCode() : financialYear.trim();
        Matcher match = YEAR.matcher(year);
        if (!match.matches()) {
            throw new InvalidInputException("Write the financial year like 2026-27.");
        }
        LocalDate from = LocalDate.of(Integer.parseInt(match.group(1)), 4, 1);
        LocalDate to = from.plusYears(1).minusDays(1);

        Map<ExpenseCategory, BigDecimal> budgeted = new EnumMap<>(ExpenseCategory.class);
        for (BudgetAllocation a : budgets.findByCommunityIdAndFinancialYearOrderByCategoryAsc(communityId, year)) {
            budgeted.merge(a.getCategory(), value(a.getAllocatedAmount()), BigDecimal::add);
        }
        Map<ExpenseCategory, BigDecimal> spent = new EnumMap<>(ExpenseCategory.class);
        for (SocietyExpense e : expenses.findByCommunityIdOrderByCreatedAtDesc(communityId)) {
            if (counts(e, from, to)) {
                spent.merge(BudgetService.mapCategory(e.getCategory()), value(e.getAmount()), BigDecimal::add);
            }
        }

        List<Line> lines = new ArrayList<>();
        BigDecimal totalBudget = BigDecimal.ZERO;
        BigDecimal totalSpent = BigDecimal.ZERO;
        for (ExpenseCategory category : ExpenseCategory.values()) {
            if (!budgeted.containsKey(category) && !spent.containsKey(category)) {
                continue;
            }
            BigDecimal budget = budgeted.getOrDefault(category, BigDecimal.ZERO);
            BigDecimal used = spent.getOrDefault(category, BigDecimal.ZERO);
            Integer percent = budget.signum() == 0 ? null
                    : used.multiply(BigDecimal.valueOf(100)).divide(budget, 0, RoundingMode.HALF_UP).intValue();
            lines.add(new Line(label(category), budget, used, budget.subtract(used), percent));
            totalBudget = totalBudget.add(budget);
            totalSpent = totalSpent.add(used);
        }
        return new Report(year, from, to, totalBudget, totalSpent, totalBudget.subtract(totalSpent), lines);
    }

    private static boolean counts(SocietyExpense e, LocalDate from, LocalDate to) {
        if (e.getStatus() != SocietyExpense.ApprovalStatus.APPROVED && e.getStatus() != SocietyExpense.ApprovalStatus.PAID) {
            return false;
        }
        LocalDate date = e.getMakerDate() != null ? e.getMakerDate()
                : e.getCreatedAt() != null ? e.getCreatedAt().toLocalDate() : null;
        return date != null && !date.isBefore(from) && !date.isAfter(to);
    }

    /** "OpEx_Maintenance" and "SECURITY" as people would write them. */
    static String label(ExpenseCategory category) {
        String name = category.name().replace("OpEx_", "").replace("CapEx_", "New ").replace('_', ' ');
        return name.substring(0, 1).toUpperCase() + name.substring(1).toLowerCase();
    }

    private static BigDecimal value(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
