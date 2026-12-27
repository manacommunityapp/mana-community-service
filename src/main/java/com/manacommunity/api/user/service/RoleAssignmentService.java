package com.manacommunity.api.user.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.rbac.temporary.TemporaryRoleRepository;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.service.RoleService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** The one way an administrator changes which roles a person holds. */
@Service
@RequiredArgsConstructor
public class RoleAssignmentService {

    private static final String SUPER_ADMIN = "SUPER_ADMIN";

    private final AppUserRepository users;
    private final RoleService roles;
    private final RolePermissionService rolePermissions;
    private final TemporaryRoleRepository temporaryRoles;

    /** @param targetRoles every role the person is to hold from now on, in upper case */
    @Transactional
    public AppUser assign(AppUser admin, AppUser user, Collection<String> targetRoles) {
        if (targetRoles.isEmpty()) {
            throw new InvalidInputException("At least one role is required");
        }

        List<String> distinctRoles = new ArrayList<>(targetRoles.stream().distinct().toList());
        // Every user always retains the USER base role
        if (distinctRoles.stream().noneMatch(r -> r.equalsIgnoreCase("USER"))) {
            distinctRoles.add("USER");
        }

        // Non-super-admins may only change roles within their own community.
        if (!admin.hasRole(SUPER_ADMIN)) {
            Long adminCommunityId = admin.getCommunity() != null ? admin.getCommunity().getId() : null;
            Long userCommunityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
            if (adminCommunityId == null || !adminCommunityId.equals(userCommunityId)) {
                throw new UnauthorizedActionException("You can only manage roles within your own community.");
            }
        }
        AccessRules.requireMayManage(admin, user);
        AccessRules.requireMayGrant(admin, distinctRoles);
        // The account has one set of roles. Replacing it from a society it is only visiting would strip its own.
        if (!admin.hasRole(SUPER_ADMIN) && user.getCommunity() != null && user.isAwayFrom(user.getCommunity().getId())) {
            throw new UnauthorizedActionException("This account's roles are held in another community.");
        }

        // Resolve ALL role entities and build the authoritative userRoles set.
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        Set<Role> resolvedRoles = new LinkedHashSet<>();
        for (String name : distinctRoles) {
            Role role = roles.findOrCreateRole(name, communityId);
            if (role != null) resolvedRoles.add(role);
        }

        // Derive the comma-string from the set (canonical order = sorted names).
        String joined = resolvedRoles.stream().map(Role::getName).sorted().collect(Collectors.joining(", "));
        String previousRoles = user.accountRole();
        user.setRole(joined);
        user.setRoleCommunityId(communityId);
        user.setUserRoles(resolvedRoles);

        // Primary roleEntity FK (backward compat — points to the first resolved role).
        Role primary = resolvedRoles.isEmpty()
                ? roles.findOrCreateRole(distinctRoles.get(0), communityId)
                : resolvedRoles.iterator().next();
        if (primary == null) {
            throw new InvalidInputException("Failed to resolve role: " + distinctRoles.get(0));
        }
        user.setRoleEntity(primary);

        // Track who changed the role and when
        user.setRoleChangedAt(LocalDateTime.now());
        user.setRoleChangedBy(admin.getId());

        users.save(user);

        // Its permissions come from the roles themselves, so a later change to a role reaches it too.
        rolePermissions.rolesReassigned(user.getId(), previousRoles, joined);

        // A role held for good no longer ends on a date.
        if (communityId != null) {
            temporaryRoles.closeAll(communityId, user.getId(), resolvedRoles.stream()
                    .map(role -> role.getName().toUpperCase(Locale.ROOT)).toList(), LocalDateTime.now());
        }
        return user;
    }
}
