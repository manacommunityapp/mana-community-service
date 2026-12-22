package com.manacommunity.api.finance.service;

import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;

import java.util.Set;

/**
 * Who may move a society's money. Reading the books needs only VIEW_ADMIN; recording and,
 * above all, approving and paying need a finance role. VIEW_ADMIN alone (view-only admins,
 * facility managers, staff) is not enough.
 */
public final class FinanceRoles {

    private FinanceRoles() {}

    /** Record bills, expenses and received payments, and verify expenses. */
    public static final Set<String> RECORDERS = Set.of(
            "SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "FINANCE_MGMT_ADMIN", "FINANCE_ADMIN",
            "TREASURER", "ACCOUNTANT", "CASHIER", "SECRETARY", "PRESIDENT", "ESTATE_MANAGER");

    /** Approve bills and expenses and pay money out. */
    public static final Set<String> APPROVERS = Set.of(
            "SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "FINANCE_MGMT_ADMIN", "FINANCE_ADMIN",
            "TREASURER", "SECRETARY", "PRESIDENT");

    public static void requireRecorder(UserPrincipal principal) {
        require(principal, RECORDERS, "record society finance entries");
    }

    public static void requireApprover(UserPrincipal principal) {
        require(principal, APPROVERS, "approve or pay society money");
    }

    static boolean holdsAny(UserPrincipal principal, Set<String> roles) {
        if (principal == null || principal.getAuthorities() == null) return false;
        return principal.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
                .anyMatch(roles::contains);
    }

    private static void require(UserPrincipal principal, Set<String> roles, String action) {
        if (!holdsAny(principal, roles)) {
            throw new AccessDeniedException("Your role cannot " + action);
        }
    }
}
