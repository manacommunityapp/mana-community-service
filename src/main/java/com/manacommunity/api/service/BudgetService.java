package com.manacommunity.api.service;

import com.manacommunity.api.dto.BudgetAllocationRequest;
import com.manacommunity.api.finance.entity.SocietyExpense;
import com.manacommunity.api.finance.entity.SocietyVendorBill;
import com.manacommunity.api.finance.repository.SocietyExpenseRepository;
import com.manacommunity.api.finance.repository.SocietyVendorBillRepository;
import com.manacommunity.api.model.BudgetAllocation;
import com.manacommunity.api.model.ExpenseCategory;
import com.manacommunity.api.repository.BudgetAllocationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
public class BudgetService {

    private final BudgetAllocationRepository budgetAllocationRepository;

    @Autowired(required = false)
    private SocietyExpenseRepository societyExpenseRepository;

    @Autowired(required = false)
    private SocietyVendorBillRepository societyVendorBillRepository;

    public BudgetService(BudgetAllocationRepository budgetAllocationRepository) {
        this.budgetAllocationRepository = budgetAllocationRepository;
    }

    @Transactional
    public List<BudgetAllocation> getAllocations(Long communityId, String financialYear) {
        List<BudgetAllocation> list = budgetAllocationRepository
                .findByCommunityIdAndFinancialYearOrderByCategoryAsc(communityId, financialYear);
        if (societyExpenseRepository != null) {
            List<SocietyExpense> approvedExpenses = societyExpenseRepository.findByCommunityIdOrderByCreatedAtDesc(communityId)
                    .stream()
                    .filter(e -> e.getStatus() == SocietyExpense.ApprovalStatus.APPROVED
                            || e.getStatus() == SocietyExpense.ApprovalStatus.PAID)
                    .toList();
            for (BudgetAllocation alloc : list) {
                BigDecimal computed = approvedExpenses.stream()
                        .filter(e -> mapCategory(e.getCategory()) == alloc.getCategory())
                        .map(e -> e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                if (computed.compareTo(alloc.getSpentAmount() != null ? alloc.getSpentAmount() : BigDecimal.ZERO) > 0) {
                    alloc.setSpentAmount(computed);
                    budgetAllocationRepository.save(alloc);
                }
            }
        }
        return list;
    }

    @Transactional
    public BudgetAllocation upsertAllocation(Long communityId, BudgetAllocationRequest request) {
        BudgetAllocation allocation = budgetAllocationRepository
                .findByCommunityIdAndFinancialYearAndCategory(communityId, request.getFinancialYear(), request.getCategory())
                .orElseGet(BudgetAllocation::new);
        allocation.setCommunityId(communityId);
        allocation.setFinancialYear(request.getFinancialYear());
        allocation.setCategory(request.getCategory());
        allocation.setAllocatedAmount(request.getAllocatedAmount());
        if (allocation.getSpentAmount() == null) {
            allocation.setSpentAmount(BigDecimal.ZERO);
        }
        allocation.setNotes(request.getNotes());
        return budgetAllocationRepository.save(allocation);
    }

    /**
     * Enforces budget overrun guard when an explicit {@link BudgetAllocation} exists
     * for {@code (communityId, financialYear, category)} and increments {@code spentAmount}.
     */
    @Transactional
    public void assertWithinBudgetAndConsume(Long communityId,
                                             String financialYear,
                                             ExpenseCategory category,
                                             BigDecimal additionalSpend) {
        if (communityId == null || category == null || additionalSpend == null
                || additionalSpend.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        String fy = (financialYear != null && !financialYear.isBlank()) ? financialYear : currentFinancialYearCode();
        Optional<BudgetAllocation> opt = budgetAllocationRepository
                .findByCommunityIdAndFinancialYearAndCategory(communityId, fy, category);
        if (opt.isEmpty()) {
            return;
        }
        BudgetAllocation alloc = opt.get();
        BigDecimal currentSpent = alloc.getSpentAmount() != null ? alloc.getSpentAmount() : BigDecimal.ZERO;
        BigDecimal projected = currentSpent.add(additionalSpend);
        if (alloc.getAllocatedAmount() != null && projected.compareTo(alloc.getAllocatedAmount()) > 0) {
            throw new IllegalStateException("Budget exceeded for " + category + " in FY " + fy
                    + ": allocated=₹" + alloc.getAllocatedAmount() + ", alreadySpent=₹" + currentSpent
                    + ", requested=₹" + additionalSpend);
        }
        alloc.setSpentAmount(projected);
        budgetAllocationRepository.save(alloc);
    }

    public static String currentFinancialYearCode() {
        LocalDate now = LocalDate.now();
        int startYear = now.getMonthValue() >= 4 ? now.getYear() : now.getYear() - 1;
        return startYear + "-" + String.format("%02d", (startYear + 1) % 100);
    }

    public static ExpenseCategory mapCategory(String rawCategory) {
        if (rawCategory == null || rawCategory.isBlank()) {
            return ExpenseCategory.OpEx_Maintenance;
        }
        String norm = rawCategory.trim().toUpperCase();
        for (ExpenseCategory cat : ExpenseCategory.values()) {
            if (cat.name().equalsIgnoreCase(norm)) {
                return cat;
            }
        }
        if (norm.contains("ELEVATOR") || norm.contains("LIFT") || norm.contains("STP")
                || norm.contains("DG") || norm.contains("AMC") || norm.contains("PLUMB") || norm.contains("REPAIR")) {
            return ExpenseCategory.OpEx_Maintenance;
        }
        if (norm.contains("SECURITY")) return ExpenseCategory.SECURITY;
        if (norm.contains("CLEAN") || norm.contains("HOUSEKEEP")) return ExpenseCategory.CLEANING;
        if (norm.contains("ELECTRIC") || norm.contains("POWER")) return ExpenseCategory.ELECTRICITY;
        if (norm.contains("WATER")) return ExpenseCategory.WATER;
        if (norm.contains("GARDEN")) return ExpenseCategory.GARDENING;
        if (norm.contains("EVENT")) return ExpenseCategory.EVENTS;
        return ExpenseCategory.OpEx_Other;
    }
}
