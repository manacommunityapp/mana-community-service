package com.manacommunity.api.controller;

import static com.manacommunity.api.constants.PermissionConstants.*;
import com.manacommunity.api.dto.RoleDetailsResponse;
import com.manacommunity.api.dto.UserRoleSummary;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.model.RolePermission;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.service.RoleService;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.constants.PermissionCatalogue;
import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.dto.PermissionModuleResponse;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.rbac.history.RoleChangeResponse;
import com.manacommunity.api.rbac.history.RoleHistoryService;
import com.manacommunity.api.security.AccessRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/roles")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
@RequiredArgsConstructor
public class RolePermissionController {

    private final RolePermissionService rolePermissionService;
    private final LoggedInUserService loggedInUserService;
    private final RoleService roleService;
    private final AppUserRepository appUserRepo;
    private final CommunityModuleService communityModuleService;
    private final RoleHistoryService roleHistory;

    /**
     * GET /api/roles/permissions
     * Returns all roles mapped to their active permission keys, scoped to the caller's community.
     */
    @GetMapping("/permissions")
    public ResponseEntity<Map<String, List<String>>> getAllRolePermissions(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = resolveCommunityId(principal);
        return ResponseEntity.ok(rolePermissionService.getAllRolePermissions(communityId));
    }

    /**
     * GET /api/roles/permissions/template
     * Returns all global parent/template role permissions (not scoped to any community).
     * Used by the "Access & Roles" UI to import parent menu permissions into the community matrix.
     */
    @GetMapping("/permissions/template")
    public ResponseEntity<Map<String, List<String>>> getTemplateRolePermissions() {
        return ResponseEntity.ok(rolePermissionService.getAllRolePermissions(null));
    }

    /**
     * GET /api/roles/details
     * Returns all roles with their permission lists as structured DTOs,
     * scoped to the caller's community. Designed for the "Access &amp; Roles" admin UI page.
     *
     * Response shape per item:
     * <pre>
     * {
     *   "id": 5,
     *   "name": "SPORTS_ADMIN",
     *   "communityId": 1,
     *   "permissions": ["View Sports", "Manage Sports", ...],
     *   "userCount": 3
     * }
     * </pre>
     */
    @GetMapping("/details")
    public ResponseEntity<List<RoleDetailsResponse>> getRoleDetails(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = resolveCommunityId(principal);
        return ResponseEntity.ok(rolePermissionService.getRoleDetails(communityId));
    }

    /**
     * GET /api/roles/{roleName}/users
     * Returns all users assigned to the given role within the caller's community.
     * Used by the "Users &amp; Roles" admin UI page to display users per role.
     *
     * Response shape per item:
     * <pre>
     * {
     *   "id": 42,
     *   "fullName": "Alice",
     *   "email": "alice@example.com",
     *   "roles": ["SPORTS_ADMIN", "USER"],
     *   "permissions": [...]
     * }
     * </pre>
     */
    @GetMapping("/{roleName}/users")
    public ResponseEntity<List<UserRoleSummary>> getUsersByRole(
            @PathVariable String roleName,
            @AuthenticationPrincipal UserPrincipal principal) {

        Long communityId = resolveCommunityId(principal);

        List<AppUser> users = (communityId != null)
                ? appUserRepo.findByCommunityIdAndUserRoleName(communityId, roleName)
                : appUserRepo.findByUserRoleName(roleName);

        List<UserRoleSummary> result = users.stream().map(u -> {
            List<String> roleNames = storedRoles(u);

            // Derive permissions: user-override rows first, then role templates
            List<String> perms = resolvePermissions(u);

            return UserRoleSummary.builder()
                    .id(u.getId())
                    .fullName(u.getFullName())
                    .email(u.getEmail())
                    .phone(u.getPhone())
                    .flatNo(u.getFlatNo())
                    .block(u.getBlock())
                    .kycStatus(u.getKycStatus())
                    .isActive(u.getIsActive())
                    .communityId(u.getCommunity() != null ? u.getCommunity().getId() : null)
                    .roles(roleNames)
                    .permissions(perms)
                    .build();
        }).toList();

        return ResponseEntity.ok(result);
    }

    /**
     * GET /api/roles/{role}/permissions
     * Returns the active permission keys for the specified role.
     */
    @GetMapping("/{role}/permissions")
    public ResponseEntity<List<String>> getRolePermissions(
            @PathVariable String role,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = resolveCommunityId(principal);
        Map<String, List<String>> all = rolePermissionService.getAllRolePermissions(communityId);
        return ResponseEntity.ok(all.getOrDefault(role, List.of()));
    }

    /**
     * PUT /api/roles/{role}/permissions
     * Overwrites permissions for a role (no userId) or for a specific user override (userId provided).
     */
    @PutMapping("/{role}/permissions")
    public ResponseEntity<Void> updateRolePermissions(
            @PathVariable String role,
            @RequestBody List<String> permissions,
            @RequestParam(required = false) Long userId,
            @AuthenticationPrincipal UserPrincipal principal) {

        AppUser caller = loggedInUserService.resolve(principal);
        Long communityId = AccessRules.societyWhoseRolesAreManagedBy(caller);
        AccessRules.requireMayGrant(caller, List.of(role));
        if (userId != null) {
            AccessRules.requireMayManage(caller, appUserRepo.findById(userId)
                    .orElseThrow(() -> new ResourceNotFoundException("User", userId)));
            rolePermissionService.updateUserPermissions(userId, role, permissions, communityId);
        } else {
            rolePermissionService.updateRolePermissions(role, communityId, permissions);
        }
        return ResponseEntity.ok().build();
    }

    /**
     * GET /api/roles
     * Returns a list of all roles.
     */
    @GetMapping
    public ResponseEntity<List<Role>> getRoles(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = resolveCommunityId(principal);
        return ResponseEntity.ok(roleService.getAllRoles(communityId));
    }

    /**
     * POST /api/roles
     * Creates a new role.
     */
    @PostMapping
    public ResponseEntity<?> createRole(@RequestBody Map<String, String> body,
                                        @AuthenticationPrincipal UserPrincipal principal) {
        String roleName = body.get("name");
        Role saved = roleService.createRole(roleName, resolveCommunityId(principal));
        return ResponseEntity.ok(saved);
    }

    /** DELETE /api/roles/{role}: deletes a custom role that nobody holds. */
    @DeleteMapping("/{role}")
    public ResponseEntity<Void> deleteRole(@PathVariable String role, @AuthenticationPrincipal UserPrincipal principal) {
        rolePermissionService.deleteRole(role, resolveCommunityId(principal));
        return ResponseEntity.noContent().build();
    }

    /** GET /api/roles/catalogue: every permission a role can be given, by module. */
    @GetMapping("/catalogue")
    public ResponseEntity<List<PermissionModuleResponse>> getCatalogue(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = resolveCommunityId(principal);
        List<String> enabled = communityId == null ? null : communityModuleService.getEnabledModuleKeys(communityId);
        return ResponseEntity.ok(PermissionCatalogue.MODULES.stream()
                .map(m -> new PermissionModuleResponse(m.key(), m.label(),
                        enabled == null || enabled.contains(m.key()), m.permissions()))
                .toList());
    }

    /** GET /api/roles/history: who changed which role, or whose, newest first. */
    @GetMapping("/history")
    public ResponseEntity<PagedResponse<RoleChangeResponse>> getHistory(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Long personId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(roleHistory.list(resolveCommunityId(principal), role, personId, page, size));
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private Long resolveCommunityId(UserPrincipal principal) {
        return AccessRules.societyWhoseRolesAreManagedBy(loggedInUserService.resolve(principal));
    }

    /**
     * Returns the effective permissions for a user properly scoped to their community.
     */
    /** The roles an account holds, from its role links and its role text: some accounts have only the text. */
    private static List<String> storedRoles(AppUser user) {
        java.util.Set<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        if (user.getUserRoles() != null) {
            user.getUserRoles().forEach(role -> names.add(role.getName()));
        }
        if (user.accountRole() != null) {
            java.util.Arrays.stream(user.accountRole().split(",")).map(String::trim)
                    .filter(name -> !name.isEmpty()).forEach(names::add);
        }
        return List.copyOf(names);
    }

    private List<String> resolvePermissions(AppUser user) {
        if (user == null || user.getId() == null) {
            return java.util.Collections.emptyList();
        }
        return rolePermissionService.getEffectivePermissionsForUser(user);
    }
}
