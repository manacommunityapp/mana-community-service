package com.manacommunity.api.clubhouse.service;

import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/**
 * Who may act on one flat's clubhouse tab and guest passes. The society check in the
 * controller is not enough: without this, any resident could read, approve or bill
 * another flat by changing {@code flatId}.
 */
@Component
@RequiredArgsConstructor
public class ClubhouseFlatAccess {

    /** Clubhouse counter and office staff, who serve every flat in their society. */
    static final Set<String> COUNTER_ROLES = Set.of(
            "SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "MANAGER", "STAFF", "FINANCE_ADMIN",
            "ESTATE_MANAGER", "FACILITY_MANAGER", "FACILITY_ADMIN", "BOOKINGS_ADMIN");

    private final CommunityMembershipService membershipService;
    private final CommunityFlatRepository flatRepository;

    /** A resident of this flat (active membership), or a society admin. */
    public void assertResident(UserPrincipal principal, AppUser caller, long societyId, long flatId) {
        if (isSocietyAdmin(principal, caller)) {
            assertFlatInSociety(societyId, flatId);
            return;
        }
        if (!membershipService.isUserAuthorizedForProperty(caller, societyId, flatId)) {
            throw new AccessDeniedException("You are not a resident of this flat");
        }
    }

    /**
     * Only the flat's own residents. Used for approving a charge on the flat's tab: that
     * approval is the resident's confirmation, so staff must not give it for them.
     */
    public void assertOwnFlat(AppUser caller, long societyId, long flatId) {
        if (!membershipService.isUserAuthorizedForProperty(caller, societyId, flatId)) {
            throw new AccessDeniedException("Only a resident of this flat can do this");
        }
    }

    /** Counter staff may serve any flat, but only one that really is in their society. */
    public void assertCounterOrResident(UserPrincipal principal, AppUser caller, long societyId, long flatId) {
        if (holdsAny(principal, caller, COUNTER_ROLES)) {
            assertFlatInSociety(societyId, flatId);
            return;
        }
        assertResident(principal, caller, societyId, flatId);
    }

    public void assertFlatInSociety(long societyId, long flatId) {
        Optional<CommunityFlat> flat = flatRepository.findById(flatId);
        boolean inSociety = flat.map(CommunityFlat::getCommunity)
                .map(c -> c.getId() != null && c.getId() == societyId)
                .orElse(false);
        if (!inSociety) throw new AccessDeniedException("That flat is not in this society");
    }

    public boolean isCounterStaff(UserPrincipal principal, AppUser caller) {
        return holdsAny(principal, caller, COUNTER_ROLES);
    }

    private static boolean isSocietyAdmin(UserPrincipal principal, AppUser caller) {
        return holdsAny(principal, caller, Set.of("SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN"));
    }

    private static boolean holdsAny(UserPrincipal principal, AppUser caller, Set<String> roles) {
        if (principal != null && principal.getAuthorities() != null) {
            boolean viaAuthorities = principal.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
                    .anyMatch(roles::contains);
            if (viaAuthorities) return true;
        }
        return caller != null && roles.stream().anyMatch(caller::hasRole);
    }
}
