package com.manacommunity.api.security;

import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;

import java.util.List;

/** Who may manage society-wide gate and security registers. */
public final class CommunityStaff {

    private static final List<String> ROLES = List.of("SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "ESTATE_MANAGER",
            "FACILITY_MANAGER", "SECURITY", "SECURITY_HEAD", "SECURITY_STAFF", "SECURITY_GUARD", "GUARD");

    private CommunityStaff() {
    }

    public static boolean is(AppUser user) {
        return user != null && ROLES.stream().anyMatch(user::hasRole);
    }

    public static void require(AppUser user) {
        if (!is(user)) {
            throw new UnauthorizedActionException("Community staff role required");
        }
    }

    public static Long communityOf(AppUser user) {
        if (user.getCommunity() == null) {
            throw new UnauthorizedActionException("You are not linked to a community");
        }
        return user.getCommunity().getId();
    }
}
