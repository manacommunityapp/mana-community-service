package com.manacommunity.api.service;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.user.service.LoggedInUserService;

import static com.manacommunity.api.constants.PermissionConstants.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.RolePermission;
import com.manacommunity.api.repository.CommunityModuleRepository;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class PermissionCheckService {

    private final RolePermissionRepository rolePermissionRepository;
    private final CommunityModuleRepository communityModuleRepository;
    private final LoggedInUserService loggedInUserService;

    public boolean hasAnyPermission(UserPrincipal principal, String... requiredPermissions) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.hasRole(ROLE_SUPER_ADMIN) || user.hasRole(ROLE_ADMIN) || user.hasRole(ROLE_COMMUNITY_ADMIN)) {
            return true;
        }
        Set<String> userPerms = loadPermissionsFromDB(user);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return Arrays.stream(requiredPermissions)
                .anyMatch(p -> userPerms.contains(p) && isModuleEnabledForPermission(communityId, p));
    }

    public void requireAnyPermission(UserPrincipal principal, String... requiredPermissions) {
        if (!hasAnyPermission(principal, requiredPermissions)) {
            throw new AccessDeniedException("Insufficient permissions. Required any of: "
                    + String.join(", ", requiredPermissions));
        }
    }

    public boolean hasAllPermissions(UserPrincipal principal, String... requiredPermissions) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.hasRole(ROLE_SUPER_ADMIN) || user.hasRole(ROLE_ADMIN) || user.hasRole(ROLE_COMMUNITY_ADMIN)) {
            return true;
        }
        Set<String> userPerms = loadPermissionsFromDB(user);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return Arrays.stream(requiredPermissions)
                .allMatch(p -> userPerms.contains(p) && isModuleEnabledForPermission(communityId, p));
    }

    private boolean isModuleEnabledForPermission(Long communityId, String permissionKey) {
        String moduleKey = ModuleConstants.getModuleForPermission(permissionKey);
        if (moduleKey == null || communityId == null) {
            return true;
        }
        return communityModuleRepository.isModuleEnabled(communityId, moduleKey);
    }

    private Set<String> loadPermissionsFromDB(AppUser user) {
        Long currentCommunityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        // Grants made to the account itself stay in the society its roles are held in, and so does its role record.
        boolean away = user.isAwayFrom(currentCommunityId);
        List<RolePermission> userPerms = rolePermissionRepository.findByUserId(user.getId());
        if (!userPerms.isEmpty() && !away) {
            // A role held until a date comes on top of them for as long as it lasts.
            Set<String> own = permissionsOf(user.temporaryRolesIn(currentCommunityId), currentCommunityId);
            userPerms.forEach(granted -> own.add(granted.getPermissionKey()));
            return own;
        }

        Set<String> roleNames = new HashSet<>();
        if (user.effectiveUserRoles() != null) {
            user.effectiveUserRoles().stream().filter(Objects::nonNull).forEach(role -> addRoleNames(roleNames, role.getName()));
        }
        addRoleNames(roleNames, user.getRole());
        if (!away && user.getRoleEntity() != null) {
            addRoleNames(roleNames, user.getRoleEntity().getName());
        }

        return permissionsOf(roleNames, currentCommunityId);
    }

    private Set<String> permissionsOf(Collection<String> roleNames, Long communityId) {
        Set<String> permissions = new HashSet<>();
        for (String roleName : roleNames) {
            permissions.addAll(rolePermissionRepository.findPermissionKeysForRole(roleName, communityId));
        }
        return permissions;
    }

    /** One stored value can carry several roles, such as "ADMIN, USER". */
    private static void addRoleNames(Set<String> into, String commaSeparated) {
        if (commaSeparated == null) {
            return;
        }
        for (String name : commaSeparated.split(",")) {
            if (!name.isBlank()) {
                into.add(name.trim().toUpperCase(Locale.ROOT));
            }
        }
    }
}
