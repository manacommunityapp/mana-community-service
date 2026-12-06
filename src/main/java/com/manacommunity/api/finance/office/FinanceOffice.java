package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;

import java.util.List;

/** Who may run the society's books: verify payments, waive fees, keep registers. */
public final class FinanceOffice {

    private static final List<String> ROLES = List.of("SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "ADMIN_HUB_ADMIN",
            "COMMUNITY_MGMT_ADMIN", "FINANCE_MGMT_ADMIN", "TREASURER", "ACCOUNTANT", "ESTATE_MANAGER");

    private FinanceOffice() {
    }

    public static boolean is(AppUser user) {
        return ROLES.stream().anyMatch(user::hasRole);
    }

    public static Long require(AppUser user) {
        if (!is(user)) {
            throw new UnauthorizedActionException("Only the society's finance office can do this.");
        }
        if (user.getCommunity() == null) {
            throw new UnauthorizedActionException("You are not linked to a community");
        }
        return user.getCommunity().getId();
    }

    public static Long communityOf(AppUser user) {
        if (user.getCommunity() == null) {
            throw new UnauthorizedActionException("You are not linked to a community");
        }
        return user.getCommunity().getId();
    }
}
