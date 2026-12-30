package com.manacommunity.api.payments.controller;

import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;

final class PaymentControllerAuth {

    static final String FINANCE_STAFF_EXPR =
            "hasAuthority('View Admin') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT')";

    private static final Set<String> FINANCE_AUTHORITIES = Set.of(
            "View Admin",
            "ROLE_ADMIN", "ROLE_SUPER_ADMIN", "ROLE_COMMUNITY_ADMIN",
            "ROLE_FINANCE_MGMT_ADMIN", "ROLE_FINANCE_MANAGER", "ROLE_TREASURER", "ROLE_ACCOUNTANT",
            "ADMIN", "SUPER_ADMIN", "COMMUNITY_ADMIN", "FINANCE_MGMT_ADMIN", "FINANCE_MANAGER", "TREASURER", "ACCOUNTANT"
    );

    private PaymentControllerAuth() {
    }

    static Long requireCommunityId(UserPrincipal principal) {
        if (principal == null || principal.getCommunityId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An active community context is required");
        }
        return principal.getCommunityId();
    }

    static Long requireUserId(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal.getUserId();
    }

    static boolean isFinanceStaff(UserPrincipal principal) {
        if (principal == null || principal.getAuthorities() == null) {
            return false;
        }
        for (GrantedAuthority authority : principal.getAuthorities()) {
            if (FINANCE_AUTHORITIES.contains(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    /** Money goes back only when the finance office decides so, never because the payer asked. */
    static void requireFinanceStaff(UserPrincipal principal) {
        if (!isFinanceStaff(principal)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the finance office can refund a payment");
        }
    }
}
