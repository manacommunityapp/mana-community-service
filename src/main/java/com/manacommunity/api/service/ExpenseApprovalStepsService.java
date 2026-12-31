package com.manacommunity.api.service;

import com.manacommunity.api.cfbos.approval.entity.ApprovalStep;
import com.manacommunity.api.cfbos.approval.entity.CfbosApprovalWorkflow;
import com.manacommunity.api.cfbos.approval.service.ApprovalWorkflowService;
import com.manacommunity.api.cfbos.expense.engine.ExpenseEngine;
import com.manacommunity.api.constants.permissions.AdminPermissions;
import com.manacommunity.api.dto.ExpenseApprovalSteps;
import com.manacommunity.api.dto.ExpenseApprovalSteps.ApproverRole;
import com.manacommunity.api.dto.RoleDetailsResponse;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.finance.service.FinanceBusinessExpenseService;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Lets a society choose who approves its expenses, and in which order. */
@Service
@RequiredArgsConstructor
public class ExpenseApprovalStepsService {

    static final int MOST_STEPS = 5;

    /** Left out of the role list because its permissions are fixed; it can always open the Expenses page. */
    private static final String SOCIETY_HEAD = "COMMUNITY_ADMIN";
    private static final List<String> MAY_CHANGE = List.of("SUPER_ADMIN", "ADMIN", "SOCIETY_ADMIN", "COMMUNITY_ADMIN");

    private final ApprovalWorkflowService approvals;
    private final RolePermissionService rolePermissions;
    private final AppUserRepository users;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public ExpenseApprovalSteps get(AppUser viewer) {
        Long communityId = viewer.getCommunity().getId();
        Optional<CfbosApprovalWorkflow> workflow = approvals.activeWorkflow(ExpenseService.APPROVAL_TYPE, communityId);
        List<String> steps = workflow.map(w -> w.getSteps().stream().map(ApprovalStep::getApproverRole).toList()).orElse(List.of());
        BigDecimal autoApproveBelow = workflow.map(w -> w.getSteps().get(0).getAutoApproveBelow()).orElse(null);
        return new ExpenseApprovalSteps(steps, autoApproveBelow, approverRoles(communityId),
                MAY_CHANGE.stream().anyMatch(viewer::hasRole));
    }

    @Transactional
    public ExpenseApprovalSteps change(ExpenseApprovalSteps.Change change, AppUser actor) {
        Long communityId = actor.getCommunity().getId();
        List<String> steps = change.steps() == null ? List.of() : change.steps().stream()
                .map(role -> role == null ? "" : role.trim().toUpperCase(Locale.ROOT)).toList();
        if (steps.size() > MOST_STEPS) {
            throw new InvalidInputException("Use at most " + MOST_STEPS + " approval steps.");
        }
        BigDecimal below = change.autoApproveBelow();
        if (below != null && below.signum() <= 0) {
            throw new InvalidInputException("The amount approved without asking must be more than zero.");
        }
        Map<String, Integer> people = approverRoles(communityId).stream()
                .collect(Collectors.toMap(ApproverRole::role, ApproverRole::people));
        for (String role : steps) {
            if (!people.containsKey(role)) {
                throw new InvalidInputException("Choose a role that can open the Expenses page for every step.");
            }
            // Each step of one expense needs a different person.
            if (people.get(role) < Collections.frequency(steps, role)) {
                throw new InvalidInputException("Not enough people hold the role " + role + " to approve every step given to it.");
            }
        }
        // One setting for every kind: kept in the books, shared out between the flats, or in the accounting module.
        for (String kind : List.of(ExpenseService.APPROVAL_TYPE, FinanceBusinessExpenseService.APPROVAL_TYPE, ExpenseEngine.APPROVAL_TYPE)) {
            approvals.replaceSteps(kind, communityId, "Society expenses", steps, below, actor.getId());
        }
        auditService.record(AuditAction.CONFIG_UPDATED, AuditModule.FINANCE, "ExpenseApprovalSteps",
                String.valueOf(communityId), "Expense approval steps",
                "steps=" + steps + " autoApproveBelow=" + (steps.isEmpty() ? null : below));
        return get(actor);
    }

    private List<ApproverRole> approverRoles(Long communityId) {
        Stream<String> allowed = rolePermissions.getRoleDetails(communityId).stream()
                .filter(role -> role.getPermissions().contains(AdminPermissions.VIEW_ADMIN))
                .map(RoleDetailsResponse::getName);
        return Stream.concat(Stream.of(SOCIETY_HEAD), allowed)
                .map(role -> role.trim().toUpperCase(Locale.ROOT)).distinct().sorted()
                .map(role -> new ApproverRole(role, users.findActiveStaffToAlert(communityId, role).size()))
                .toList();
    }
}
