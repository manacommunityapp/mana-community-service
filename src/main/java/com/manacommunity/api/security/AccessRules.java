package com.manacommunity.api.security;

import java.util.Set;
import org.springframework.security.access.AccessDeniedException;
import java.util.Locale;
import com.manacommunity.api.constants.PermissionConstants;
import org.springframework.security.core.context.SecurityContextHolder;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.exception.InvalidInputException;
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

    private static final Set<String> OFFICE_AUTHORITIES = Set.of("ROLE_ADMIN", "ROLE_SOCIETY_ADMIN",
            "ROLE_COMMUNITY_ADMIN", "ROLE_ESTATE_MANAGER", "ROLE_FACILITY_MANAGER", "ROLE_FACILITY_ADMIN");

    /** People who run events or check others in at them. */
    private static final Set<String> EVENT_STAFF_AUTHORITIES = Set.of("ROLE_EVENT_ADMIN", "ROLE_EVENTS_ADMIN",
            "ROLE_GUARD", "ROLE_SECURITY", "ROLE_SECURITY_GUARD", "ROLE_STAFF",
            "Create Event", "Manage Event Registration", "Manage Event Dashboard", "View Event People");

    private AccessRules() {
    }

    private static UserPrincipal signedIn() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof UserPrincipal user ? user : null;
    }

    private static boolean isPlatformAdmin(UserPrincipal caller) {
        return caller.getAuthorities().stream().anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    /** People who work the gate or run the society's office. */
    public static boolean isGateOrOffice(AppUser user) {
        return user != null && Arrays.stream(GATE_AND_OFFICE_ROLES).anyMatch(user::hasRole);
    }

    /** People who run the society's office, without the gate staff. */
    public static boolean isOffice(AppUser user) {
        return user != null && (isPlatformAdmin(user)
                || OFFICE_AUTHORITIES.stream().anyMatch(role -> user.hasRole(role.substring("ROLE_".length()))));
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

    /**
     * For a service that has just loaded a record: refuses unless whoever made the request belongs to the
     * record's society. Work not started by a signed-in person, such as a scheduled job, is let through;
     * every address that leads here requires sign-in.
     */
    public static void requireCallersSociety(Long communityId, String record) {
        if (!isCallersSociety(communityId)) {
            throw new ResourceNotFoundException(record + " not found");
        }
    }

    public static boolean isCallersSociety(Long communityId) {
        UserPrincipal caller = signedIn();
        if (caller == null || isPlatformAdmin(caller)) {
            return true;
        }
        Long active = TenantContext.getCommunityId();
        return communityId != null && (communityId.equals(caller.getCommunityId()) || communityId.equals(active));
    }

    /**
     * The society a request is about: the one it names, which has to be the caller's, or else the caller's own.
     */
    public static Long callersSociety(Long requested) {
        if (requested != null) {
            requireCallersSociety(requested, "Society");
            return requested;
        }
        UserPrincipal caller = signedIn();
        Long own = caller != null && caller.getCommunityId() != null ? caller.getCommunityId() : TenantContext.getCommunityId();
        if (own == null) {
            throw new InvalidInputException("Choose a society.");
        }
        return own;
    }

    /**
     * For a check that compares a record with the caller's society, when the caller has none to compare: only the
     * platform administrator, or work nobody signed in started, such as a scheduled job, may go on.
     */
    public static void requirePlatformAdminWithoutSociety(String record) {
        UserPrincipal caller = signedIn();
        if (caller != null && !isPlatformAdmin(caller)) {
            throw new AccessDeniedException(record + " belongs to another community");
        }
    }

    public static boolean isCaller(Long userId) {
        UserPrincipal caller = signedIn();
        return caller != null && userId != null && userId.equals(caller.getId());
    }

    /** For something one person owns: only they, or the office of their society, may change it. */
    public static void requireOwnerOrOffice(Long ownerId, Long communityId, String record) {
        UserPrincipal caller = signedIn();
        if (caller == null || isPlatformAdmin(caller) || Objects.equals(caller.getId(), ownerId)) {
            return;
        }
        boolean office = caller.getAuthorities().stream().anyMatch(a -> OFFICE_AUTHORITIES.contains(a.getAuthority()));
        if (!office || !isCallersSociety(communityId)) {
            throw new ResourceNotFoundException(record + " not found");
        }
    }

    /** For attendance at an event: the person themselves, or the staff or office of their society. */
    public static void requireOwnerOrEventStaff(Long ownerId, Long communityId, String record) {
        UserPrincipal caller = signedIn();
        if (caller == null || isPlatformAdmin(caller) || (ownerId != null && ownerId.equals(caller.getId()))) {
            return;
        }
        if (!isEventStaffOf(communityId)) {
            throw new ResourceNotFoundException(record + " not found");
        }
    }

    /** Whether the caller runs events, checks people in at them, or works in the office of this society. */
    public static boolean isEventStaffOf(Long communityId) {
        UserPrincipal caller = signedIn();
        if (caller == null || isPlatformAdmin(caller)) {
            return true;
        }
        return isCallersSociety(communityId) && caller.getAuthorities().stream()
                .anyMatch(a -> OFFICE_AUTHORITIES.contains(a.getAuthority())
                        || EVENT_STAFF_AUTHORITIES.contains(a.getAuthority()));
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

    /**
     * The society whose roles the caller manages. Null means the shared templates every society falls back to, so
     * only a platform administrator gets it; anyone else without a society is refused.
     */
    public static Long societyWhoseRolesAreManagedBy(AppUser caller) {
        if (isPlatformAdmin(caller)) {
            return null;
        }
        if (caller == null || caller.getCommunity() == null || caller.getCommunity().getId() == null) {
            throw new AccessDeniedException("Join a community before managing its roles.");
        }
        return caller.getCommunity().getId();
    }

    /** Roles are assigned, never given as a permission. Real permission names are words, such as "View Feed". */
    public static boolean namesARole(String permissionKey) {
        if (permissionKey == null) {
            return false;
        }
        String key = permissionKey.trim();
        return key.toUpperCase(Locale.ROOT).startsWith("ROLE_")
                || (key.equals(key.toUpperCase(Locale.ROOT))
                    && !PermissionConstants.getPermissionsForRole(key).isEmpty());
    }

    public static void requirePermissionNames(Collection<String> permissionKeys) {
        if (permissionKeys != null && permissionKeys.stream().anyMatch(AccessRules::namesARole)) {
            throw new InvalidInputException("A role cannot be given as a permission. Assign the role instead.");
        }
    }
}
