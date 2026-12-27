package com.manacommunity.api.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Who approves a society's expenses, in order.
 *
 * @param steps            the role for each step; empty when one approval by anyone on the Expenses page is enough
 * @param autoApproveBelow expenses under this amount are approved at once; empty when none are
 * @param roles            the roles that can be chosen
 * @param mayChange        whether the person asking may change the steps
 */
public record ExpenseApprovalSteps(List<String> steps, BigDecimal autoApproveBelow, List<ApproverRole> roles, boolean mayChange) {

    /** A role that can open the Expenses page, and how many active people hold it. */
    public record ApproverRole(String role, int people) {
    }

    public record Change(List<String> steps, BigDecimal autoApproveBelow) {
    }
}
