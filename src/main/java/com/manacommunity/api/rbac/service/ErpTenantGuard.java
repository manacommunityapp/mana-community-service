package com.manacommunity.api.rbac.service;

import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.platform.tenant.TenantContextHolder;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;

import java.util.Set;

/**
 * Shared authentication, committee role, and tenant-isolation helper for ERP controllers.
 * Supports both HTTP requests (where TenantSecurityFilter binds TenantContextHolder)
 * and direct controller unit tests passing {@link UserPrincipal}.
 */
public final class ErpTenantGuard {

    private static final Set<String> SUPER_ADMIN_ROLES = Set.of("ROLE_SUPER_ADMIN", "SUPER_ADMIN");

    private static final Set<String> STAFF_ROLES = Set.of(
            "ROLE_SUPER_ADMIN", "SUPER_ADMIN",
            "ROLE_ADMIN", "ADMIN",
            "ROLE_COMMUNITY_ADMIN", "COMMUNITY_ADMIN",
            "ROLE_ADMIN_HUB_ADMIN", "ADMIN_HUB_ADMIN",
            "ROLE_COMMUNITY_MGMT_ADMIN", "COMMUNITY_MGMT_ADMIN",
            "ROLE_FINANCE_MGMT_ADMIN", "FINANCE_MGMT_ADMIN",
            "ROLE_FINANCE_MANAGER", "FINANCE_MANAGER",
            "ROLE_ESTATE_MANAGER", "ESTATE_MANAGER",
            "ROLE_FACILITY_MANAGER", "FACILITY_MANAGER",
            "ROLE_FACILITY_ADMIN", "FACILITY_ADMIN",
            "ROLE_TREASURER", "TREASURER",
            "ROLE_SECRETARY", "SECRETARY",
            "ROLE_PRESIDENT", "PRESIDENT",
            "ROLE_ACCOUNTANT", "ACCOUNTANT",
            "ROLE_VENDOR_MANAGEMENT_ADMIN", "VENDOR_MANAGEMENT_ADMIN",
            "ROLE_HELPDESK_ADMIN", "HELPDESK_ADMIN",
            "ROLE_VISITORS_ADMIN", "VISITORS_ADMIN",
            "ROLE_NOTICES_ADMIN", "NOTICES_ADMIN",
            "ROLE_BOOKINGS_ADMIN", "BOOKINGS_ADMIN",
            "ROLE_MANAGER", "MANAGER",
            "ROLE_STAFF", "STAFF",
            "ROLE_GUARD", "GUARD",
            "ROLE_SECURITY", "SECURITY"
    );

    private static final Set<String> GUARD_ROLES = Set.of(
            "ROLE_SECURITY_GUARD", "SECURITY_GUARD",
            "ROLE_SECURITY_STAFF", "SECURITY_STAFF"
    );

    private ErpTenantGuard() {}

    public static void requirePrincipal(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
    }

    public static Long requireUserId(UserPrincipal principal) {
        requirePrincipal(principal);
        return principal.getUserId();
    }

    public static boolean isSuperAdmin(UserPrincipal principal) {
        if (principal == null || principal.getAuthorities() == null) {
            return false;
        }
        return principal.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(SUPER_ADMIN_ROLES::contains);
    }

    public static boolean isCommunityStaff(UserPrincipal principal) {
        if (principal == null || principal.getAuthorities() == null) {
            return false;
        }
        return principal.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(STAFF_ROLES::contains);
    }

    /**
     * Staff who may see the society's parcels and access cards. Guards are included here and not in
     * {@link #isCommunityStaff}, which also opens dues, invoices and residents' phone numbers.
     */
    public static boolean isGateStaff(UserPrincipal principal) {
        return isCommunityStaff(principal)
                || (principal != null && principal.getAuthorities() != null && principal.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .anyMatch(GUARD_ROLES::contains));
    }

    public static void requireStaff(UserPrincipal principal) {
        requirePrincipal(principal);
        if (!isCommunityStaff(principal)) {
            throw new AccessDeniedException("Community administrative or operational staff privileges required.");
        }
    }

    public static Long requireCommunityId(UserPrincipal principal) {
        requirePrincipal(principal);
        Long activeTenant = TenantContextHolder.get();
        Long principalTenant = principal.getCommunityId();
        Long resolved = principalTenant != null ? principalTenant : activeTenant;
        if (resolved == null) {
            throw new AccessDeniedException("Active community context is required.");
        }
        if (activeTenant != null && principalTenant != null && !activeTenant.equals(principalTenant) && !isSuperAdmin(principal)) {
            throw new AccessDeniedException("Token community does not match active tenant header.");
        }
        return resolved;
    }

    public static Long resolveScopedCommunityId(UserPrincipal principal, Long requestedCommunityId) {
        requirePrincipal(principal);
        if (isSuperAdmin(principal)) {
            if (requestedCommunityId != null) {
                return requestedCommunityId;
            }
            Long fallback = principal.getCommunityId() != null ? principal.getCommunityId() : TenantContextHolder.get();
            if (fallback == null) {
                throw new AccessDeniedException("Community ID is required.");
            }
            return fallback;
        }
        Long callerCommunityId = requireCommunityId(principal);
        if (requestedCommunityId != null && !callerCommunityId.equals(requestedCommunityId)) {
            throw new AccessDeniedException(
                    "Cross-community access denied: caller community " + callerCommunityId
                            + " cannot access community " + requestedCommunityId);
        }
        return callerCommunityId;
    }

    public static void requireSameCommunity(UserPrincipal principal, Long entityCommunityId) {
        requirePrincipal(principal);
        if (isSuperAdmin(principal)) {
            return;
        }
        Long callerCommunityId = requireCommunityId(principal);
        if (entityCommunityId == null || !callerCommunityId.equals(entityCommunityId)) {
            throw new AccessDeniedException("Cross-community entity access denied.");
        }
    }

    /**
     * Resolves an explicit community ID or falls back to TenantContext / TenantContextHolder,
     * failing closed if no authenticated tenant is bound.
     */
    public static Long resolveActiveCommunityId(Long explicitCommunityId) {
        Long cid = explicitCommunityId != null
                ? explicitCommunityId
                : (TenantContext.getCommunityId() != null ? TenantContext.getCommunityId() : TenantContextHolder.get());
        if (cid == null) {
            throw new AccessDeniedException("No active community tenant context bound.");
        }
        return cid;
    }
}
