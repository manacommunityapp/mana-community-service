package com.manacommunity.api.hrm.controller;

import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.repository.HrOrganizationRepository;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.springframework.security.access.AccessDeniedException;
import com.manacommunity.api.hrm.entity.HrEmployeeRole;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.hrm.service.HrRbacService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/hr/rbac")
@RequiredArgsConstructor
public class HrRbacController {

    private final HrRbacService rbacService;
    private final HrEmployeeService employeeService;
    private final LoggedInUserService loggedInUserService;
    private final HrOrganizationRepository organizationRepository;
    private final AppUserRepository userRepository;

    @GetMapping("/organizations/{orgId}/roles")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrEmployeeRole>> getAllRoles(
            @PathVariable Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.resolveAndVerifyMembership(orgId, user.getId());
        return ResponseEntity.ok(rbacService.getAllRoleAssignments(orgId));
    }

    @PostMapping("/organizations/{orgId}/roles")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HrEmployeeRole> grantRole(
            @PathVariable Long orgId,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long employeeId = Long.valueOf(body.get("employeeId").toString());
        HrmRole role = HrmRole.valueOf(body.get("role").toString());
        verifyMayDecide(orgId, user, role);
        var emp = employeeService.findByOrgAndManaUser(orgId, user.getId());
        return ResponseEntity.ok(rbacService.grantRole(orgId, employeeId, role, emp.getId()));
    }

    @DeleteMapping("/organizations/{orgId}/roles/{roleId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> revokeRole(
            @PathVariable Long orgId,
            @PathVariable Long roleId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        verifyMayDecide(orgId, user, rbacService.roleOf(orgId, roleId));
        rbacService.revokeRole(orgId, roleId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/organizations/{orgId}/employees/{employeeId}/roles")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrEmployeeRole>> getEmployeeRoles(
            @PathVariable Long orgId,
            @PathVariable Long employeeId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.resolveAndVerifyMembership(orgId, user.getId());
        return ResponseEntity.ok(rbacService.getRoles(orgId, employeeId));
    }

    /** For an organisation without an HR admin: the society's administrators choose the first one. */
    @PostMapping("/organizations/{orgId}/first-admin")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'SOCIETY_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<HrEmployeeRole> appointFirstAdmin(
            @PathVariable Long orgId,
            @RequestBody Map<String, Long> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        HrOrganization org = organizationRepository.findById(orgId)
                .filter(o -> o.getCommunityId() != null
                        && (user.hasRole("SUPER_ADMIN") || o.getCommunityId().equals(communityOf(user))))
                .orElseThrow(() -> new AccessDeniedException("This organisation is not part of your society."));
        AppUser person = body.get("manaUserId") == null ? null : userRepository.findById(body.get("manaUserId"))
                .filter(p -> org.getCommunityId().equals(communityOf(p)))
                .orElse(null);
        if (person == null) {
            throw new IllegalArgumentException("Choose a member of the organisation's society.");
        }
        return ResponseEntity.ok(rbacService.appointFirstAdmin(org, person, user.getId()));
    }

    /** HR admins decide who is an HR admin or HR manager; those two decide the other roles. */
    private void verifyMayDecide(Long orgId, AppUser user, HrmRole role) {
        if (role == HrmRole.HR_ADMIN || role == HrmRole.HR_MANAGER) {
            employeeService.verifyHrAdmin(orgId, user.getId());
        } else {
            employeeService.verifyHrAccess(orgId, user.getId());
        }
    }

    private static Long communityOf(AppUser user) {
        return user.getCommunity() == null ? null : user.getCommunity().getId();
    }
}
