package com.manacommunity.api.staff.service;

import com.manacommunity.api.dailyhelp.repository.SocietyStaffAffiliationRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import static com.manacommunity.api.constants.PermissionConstants.MANAGE_GUARDS;

/**
 * Who may see and change the access rules and leave of a staff member. A "staff id" here is the id of the
 * person's affiliation with one society, which is what the gate checks access rules by.
 */
@Component
@RequiredArgsConstructor
public class StaffAccess {

    private final SocietyStaffAffiliationRepository affiliations;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    /** The society the staff member works in. Staff of another society are reported as missing. */
    public Long communityOf(Long staffId, UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return affiliations.findById(staffId)
                .map(affiliation -> affiliation.getCommunity().getId())
                .filter(communityId -> AccessRules.inSociety(caller, communityId))
                .orElseThrow(() -> new ResourceNotFoundException("Staff member not found"));
    }

    /** Access rules decide who the gate lets in, so residents may not change them. */
    public void requireMayManageRules(UserPrincipal principal) {
        if (!AccessRules.isOffice(loggedInUserService.resolve(principal))) {
            permissionCheckService.requireAnyPermission(principal, MANAGE_GUARDS);
        }
    }
}
