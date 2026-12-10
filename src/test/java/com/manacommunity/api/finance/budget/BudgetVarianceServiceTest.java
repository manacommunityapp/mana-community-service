package com.manacommunity.api.finance.budget;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.entity.SocietyExpense;
import com.manacommunity.api.finance.repository.SocietyExpenseRepository;
import com.manacommunity.api.model.BudgetAllocation;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.ExpenseCategory;
import com.manacommunity.api.repository.BudgetAllocationRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BudgetVarianceServiceTest {

    private final BudgetAllocationRepository budgets = mock(BudgetAllocationRepository.class);
    private final SocietyExpenseRepository expenses = mock(SocietyExpenseRepository.class);
    private final BudgetVarianceService service = new BudgetVarianceService(budgets, expenses);

    @Test
    void comparesTheBudgetWithApprovedSpendingInsideTheYear() {
        when(budgets.findByCommunityIdAndFinancialYearOrderByCategoryAsc(7L, "2026-27")).thenReturn(List.of(
                BudgetAllocation.builder().category(ExpenseCategory.SECURITY).allocatedAmount(new BigDecimal("1000")).build()));
        when(expenses.findByCommunityIdOrderByCreatedAtDesc(7L)).thenReturn(List.of(
                expense("SECURITY", "750", SocietyExpense.ApprovalStatus.PAID, LocalDate.of(2026, 4, 1)),
                expense("SECURITY", "500", SocietyExpense.ApprovalStatus.APPROVED, LocalDate.of(2027, 3, 31)),
                expense("SECURITY", "999", SocietyExpense.ApprovalStatus.APPROVED, LocalDate.of(2026, 3, 31)),
                expense("SECURITY", "999", SocietyExpense.ApprovalStatus.REJECTED, LocalDate.of(2026, 6, 1)),
                expense("WATER", "200", SocietyExpense.ApprovalStatus.PAID, LocalDate.of(2026, 6, 1))));

        BudgetVarianceService.Report report = service.report(user("TREASURER"), "2026-27");

        assertThat(report.lines()).extracting(BudgetVarianceService.Line::category).containsExactly("Security", "Water");
        BudgetVarianceService.Line security = report.lines().get(0);
        assertThat(security.spent()).isEqualByComparingTo("1250");
        assertThat(security.left()).isEqualByComparingTo("-250");
        assertThat(security.percentUsed()).isEqualTo(125);
        // Spending nobody budgeted for still shows, with no percentage.
        assertThat(report.lines().get(1).percentUsed()).isNull();
        assertThat(report.spent()).isEqualByComparingTo("1450");
        assertThat(report.budget()).isEqualByComparingTo("1000");
    }

    @Test
    void theYearMustBeWrittenAsAFinancialYear() {
        assertThatThrownBy(() -> service.report(user("ADMIN"), "2026")).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void residentsCannotSeeIt() {
        assertThatThrownBy(() -> service.report(user("RESIDENT"), "2026-27"))
                .isInstanceOf(UnauthorizedActionException.class);
    }

    private static SocietyExpense expense(String category, String amount, SocietyExpense.ApprovalStatus status,
                                          LocalDate date) {
        return SocietyExpense.builder().category(category).amount(new BigDecimal(amount)).status(status)
                .makerDate(date).build();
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
