package com.manacommunity.api.security;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;

import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;

/**
 * The checks a request about somebody else's record has to pass, beyond holding the right permission:
 * the record must be in the caller's own society, and nobody below a platform administrator may touch a
 * platform administrator or make one.
 */
public final class AccessRules {

    private static final String[] GATE_AND_OFFICE_ROLES = {"SUPER_ADMIN", "ADMIN", "SOCIETY_ADMIN", "COMMUNITY_ADMIN",
            "ESTATE_MANAGER", "FACILITY_MANAGER", "FACILITY_ADMIN", "VISITORS_ADMIN", "GUARD", "SECURITY",
            "SECURITY_GUARD", "SECURITY_STAFF", "SECURITY_HEAD", "STAFF"};

    private AccessRules() {
    }

    /** People who work the gate or run the society's office. */
    public static boolean isGateOrOffice(AppUser user) {
        return user != null && Arrays.stream(GATE_AND_OFFICE_ROLES).anyMatch(user::hasRole);
    }

    public static boolean isPlatformAdmin(AppUser user) {
        return user != null && (user.hasRole("SUPER_ADMIN") || user.hasRole("ROLE_SUPER_ADMIN"));
    }

    public static boolean inSociety(AppUser caller, Long communityId) {
        if (isPlatformAdmin(caller)) {
            return true;
        }
        return caller != null && caller.getCommunity() != null && communityId != null
                && communityId.equals(caller.getCommunity().getId());
    }

    /** Answers "not found" for another society's record, so that its existence is not confirmed. */
    public static void requireSociety(AppUser caller, Long communityId, String record) {
        if (!inSociety(caller, communityId)) {
            throw new ResourceNotFoundException(record + " not found");
        }
    }

    /** Whether the caller may change, or look into, another person's account. */
    public static void requireMayManage(AppUser caller, AppUser target) {
        if (isPlatformAdmin(caller)) {
            return;
        }
        Long communityId = target == null || target.getCommunity() == null ? null : target.getCommunity().getId();
        if (isPlatformAdmin(target) || !inSociety(caller, communityId)) {
            throw new ResourceNotFoundException("User not found");
        }
    }

    /** Only a platform administrator can hand out the platform administrator role. */
    public static void requireMayGrant(AppUser caller, Collection<String> roles) {
        if (isPlatformAdmin(caller) || roles == null) {
            return;
        }
        boolean platformRole = roles.stream()
                .filter(Objects::nonNull)
                // A single value can carry several roles, as the stored role text is split on commas.
                .flatMap(value -> Arrays.stream(value.split(",")))
                .map(role -> role.toUpperCase().replaceAll("[^A-Z]", "").replaceFirst("^ROLE", ""))
                .anyMatch(role -> role.equals("SUPERADMIN") || role.equals("SUPERADMINISTRATOR"));
        if (platformRole) {
            throw new UnauthorizedActionException("Only a platform administrator can give that role.");
        }
    }
}
