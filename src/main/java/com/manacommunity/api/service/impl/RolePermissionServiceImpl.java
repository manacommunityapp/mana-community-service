package com.manacommunity.api.service.impl;

import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.rbac.history.RoleHistoryService;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.security.AuditAction;

import com.manacommunity.api.security.AuditModule;

import com.manacommunity.api.security.AuditService;

import com.manacommunity.api.dto.RoleDetailsResponse;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.model.RolePermission;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.repository.RoleRepository;
import com.manacommunity.api.service.RolePermissionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RolePermissionServiceImpl implements RolePermissionService {

    private static final String USER_OVERRIDES_REDIS_PREFIX = "auth:user_overrides:";
    private static final String NONE_SENTINEL = "__NONE__";

    private final RoleRepository roleRepo;
    private final RolePermissionRepository rolePermissionRepo;
    private final AppUserRepository appUserRepo;
    private final com.manacommunity.api.security.AuditService auditService;
    private final RoleHistoryService roleHistory;

    private StringRedisTemplate redisTemplate;

    @Value("${app.security.auth-cache.enabled:true}")
    private boolean authCacheEnabled = true;

    @Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private com.manacommunity.api.security.CommunityMembershipService membershipService;

    public void setMembershipService(com.manacommunity.api.security.CommunityMembershipService membershipService) {
        this.membershipService = membershipService;
    }

    @Autowired(required = false)
    public void setRedisTemplate(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }


    @Override
    @Transactional(readOnly = true)
    public List<RoleDetailsResponse> getRoleDetails(Long communityId) {
        List<Role> allRoles = roleRepo.findAll().stream()
                .filter(role -> role.getName() != null && !isSystemReserved(role.getName()))
                .filter(role -> {
                    if (communityId != null) {
                        return communityId.equals(role.getCommunityId())
                                || role.getCommunityId() == null;
                    }
                    return true;
                })
                .toList();

        // Separate into community-specific roles and global roles
        java.util.Map<String, Role> communityRoles = allRoles.stream()
                .filter(r -> communityId != null && communityId.equals(r.getCommunityId()))
                .collect(Collectors.toMap(r -> r.getName().toUpperCase(), r -> r, (a, b) -> a));

        java.util.Map<String, Role> globalRoles = allRoles.stream()
                .filter(r -> r.getCommunityId() == null)
                .collect(Collectors.toMap(r -> r.getName().toUpperCase(), r -> r, (a, b) -> a));

        java.util.Set<String> allRoleNames = new java.util.LinkedHashSet<>();
        allRoleNames.addAll(communityRoles.keySet());
        allRoleNames.addAll(globalRoles.keySet());

        return allRoleNames.stream().map(roleName -> {
            Role role = communityRoles.containsKey(roleName)
                    ? communityRoles.get(roleName)
                    : globalRoles.get(roleName);

            // Giving someone a shared role creates an empty society copy of it; the shared permissions still apply.
            List<String> perms = communityRoles.containsKey(roleName) ? storedPermissions(role) : List.of();
            String source = "SOCIETY";
            if (perms.isEmpty() && globalRoles.containsKey(roleName)) {
                perms = storedPermissions(globalRoles.get(roleName));
                source = "SHARED";
            }
            List<String> builtIn = PermissionConstants.getPermissionsForRole(roleName);
            if (perms.isEmpty() && !builtIn.isEmpty()) {
                perms = builtIn.stream().distinct().sorted().toList();
                source = "BUILT_IN";
            }
            boolean shared = communityId != null && globalRoles.containsKey(roleName);
            boolean resettable = !builtIn.isEmpty()
                    || (shared && !storedPermissions(globalRoles.get(roleName)).isEmpty());

            long userCount = communityId != null
                    ? appUserRepo.findByCommunityIdAndUserRoleName(communityId, role.getName()).size()
                    : appUserRepo.findByUserRoleName(role.getName()).size();

            return RoleDetailsResponse.builder()
                    .id(role.getId())
                    .name(role.getName())
                    .communityId(role.getCommunityId())
                    .permissions(perms)
                    .userCount(userCount)
                    .source(source)
                    .resettable(resettable)
                    .standard(!builtIn.isEmpty() || shared)
                    .build();
        }).toList();
    }

    private static List<String> storedPermissions(Role role) {
        return role.getPermissions().stream()
                .filter(rp -> rp.getUser() == null)
                .map(RolePermission::getPermissionKey)
                .distinct()
                .sorted()
                .toList();
    }

    @Override
    @Transactional
    public void deleteRole(String roleName, Long communityId) {
        String name = roleName == null ? "" : roleName.trim().toUpperCase();
        Role role = (communityId != null
                ? roleRepo.findByNameIgnoreCaseAndCommunityId(name, communityId)
                : roleRepo.findByNameIgnoreCaseAndCommunityIdIsNull(name))
                .orElseThrow(() -> new ResourceNotFoundException("Role", name));
        if (isSystemReserved(name) || !PermissionConstants.getPermissionsForRole(name).isEmpty()
                || (communityId != null && roleRepo.existsByNameIgnoreCaseAndCommunityIdIsNull(name))) {
            throw new InvalidInputException("This is a standard role. Reset it instead of deleting it.");
        }
        if (communityId == null && roleRepo.countByNameIgnoreCase(name) > 1) {
            throw new InvalidInputException("Societies use this role, so it cannot be deleted.");
        }
        if (appUserRepo.countHoldersOfRole(role.getId()) > 0 || appUserRepo.countTemporaryHoldersOfRole(name, communityId) > 0
                || role.getPermissions().stream().anyMatch(rp -> rp.getUser() != null)) {
            throw new InvalidInputException("People still hold this role. Give them another role first.");
        }
        List<String> permissions = storedPermissions(role);
        roleRepo.delete(role);
        rolePermsCache.clear();
        roleHistory.roleDeleted(communityId, name, permissions);
        auditService.record(AuditAction.ROLE_CHANGED, AuditModule.ADMIN, "Role", name, name,
                "deleted (community=" + communityId + ")");
    }

    /** What the role gives now: the society's own settings, or those it falls back to. */
    private List<String> permissionsOf(String roleName, Long communityId) {
        List<String> own = (communityId != null
                ? roleRepo.findByNameIgnoreCaseAndCommunityId(roleName, communityId)
                : roleRepo.findByNameIgnoreCaseAndCommunityIdIsNull(roleName))
                .map(RolePermissionServiceImpl::storedPermissions).orElse(List.of());
        return own.isEmpty() ? withoutOwnSettings(roleName, communityId) : own;
    }

    private List<String> withoutOwnSettings(String roleName, Long communityId) {
        List<String> shared = communityId == null ? List.of() : roleRepo.findByNameIgnoreCaseAndCommunityIdIsNull(roleName)
                .map(RolePermissionServiceImpl::storedPermissions).orElse(List.of());
        return shared.isEmpty() ? PermissionConstants.getPermissionsForRole(roleName) : shared;
    }

    private boolean isSystemReserved(String roleName) {
        if (roleName == null) return false;
        String upper = roleName.trim().toUpperCase();
        return upper.equals("SUPER_ADMIN") || upper.equals("SUPERADMIN") || upper.equals("SUPER_ADMINISTRATOR")
                || upper.equals("COMMUNITY_ADMIN") || upper.equals("COMMUNITYADMIN")
                || upper.equals("COMMUNITY_ADMINISTRATOR") || upper.equals("COMMUNITY ADMIN");
    }

    private static final long ROLE_PERMS_CACHE_TTL_MS = 300_000L; // 5 minutes
    private record CachedRolePermissions(long timestamp, Map<String, List<String>> permissions) {}
    private record CachedUserOverrides(long timestamp, List<String> permissions) {}
    private final java.util.concurrent.ConcurrentHashMap<Long, CachedRolePermissions> rolePermsCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, CachedUserOverrides> userOverridesCache = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    @Transactional(readOnly = true)
    public Map<String, List<String>> getAllRolePermissions(Long communityId) {
        Long cacheKey = communityId != null ? communityId : -1L;
        CachedRolePermissions cached = rolePermsCache.get(cacheKey);
        long now = System.currentTimeMillis();
        if (cached != null && (now - cached.timestamp()) < ROLE_PERMS_CACHE_TTL_MS) {
            return cached.permissions();
        }

        // Collect role-permission template rows with roleEntity fetched in single query
        List<RolePermission> allRows = rolePermissionRepo.findAllRoleTemplatesWithRoleEntity().stream()
                .filter(rp -> rp.getUser() == null)
                .filter(rp -> {
                    String rName = rp.getRole() != null ? rp.getRole().trim().toUpperCase() : "";
                    if ("SUPER_ADMIN".equals(rName) || "SUPERADMIN".equals(rName) || "SUPER_ADMINISTRATOR".equals(rName)
                            || "COMMUNITY_ADMIN".equals(rName) || "COMMUNITYADMIN".equals(rName)
                            || "COMMUNITY_ADMINISTRATOR".equals(rName) || "COMMUNITY ADMIN".equals(rName)) {
                        return false;
                    }
                    return true;
                })
                .toList();

        // Split into community-scoped and global rows
        java.util.Map<String, List<RolePermission>> communityRows = allRows.stream()
                .filter(rp -> {
                    Role re = rp.getRoleEntity();
                    return re != null && communityId != null && communityId.equals(re.getCommunityId());
                })
                .collect(Collectors.groupingBy(rp -> rp.getRole().toUpperCase()));

        java.util.Map<String, List<RolePermission>> globalRows = allRows.stream()
                .filter(rp -> {
                    Role re = rp.getRoleEntity();
                    return re == null || re.getCommunityId() == null;
                })
                .collect(Collectors.groupingBy(rp -> rp.getRole().toUpperCase()));

        // Merge: if a community-scoped entry exists for a role, use it exclusively.
        // Otherwise fall back to the global template rows.
        java.util.Map<String, List<String>> result = new java.util.LinkedHashMap<>();
        java.util.Set<String> allRoleNames = new java.util.LinkedHashSet<>();
        allRoleNames.addAll(communityRows.keySet());
        allRoleNames.addAll(globalRows.keySet());

        for (String roleName : allRoleNames) {
            List<RolePermission> rows = communityRows.containsKey(roleName)
                    ? communityRows.get(roleName)   // prefer community-scoped
                    : globalRows.get(roleName);      // fall back to global
            result.put(roleName, rows.stream()
                    .map(RolePermission::getPermissionKey)
                    .distinct()
                    .toList());
        }
        rolePermsCache.put(cacheKey, new CachedRolePermissions(now, result));
        return result;
    }

    @Override
    @Transactional
    public void updateRolePermissions(String roleName, Long communityId, List<String> permissions) {
        AccessRules.requirePermissionNames(permissions);
        String normalizedRoleName = roleName != null ? roleName.trim().toUpperCase() : "";
        rolePermsCache.clear();
        List<Long> followingTheirRoles = communityId == null
                ? List.of() : holdersWhoseGrantsOnlyRepeatTheirRoles(normalizedRoleName, communityId);
        List<String> before = permissionsOf(normalizedRoleName, communityId);

        // ── 1. Always resolve/create a COMMUNITY-SCOPED role so we never mutate the
        //       global template that other communities depend on. ─────────────────────
        Role role;
        if (communityId != null) {
            role = roleRepo.findByNameIgnoreCaseAndCommunityId(normalizedRoleName, communityId)
                    .orElseGet(() -> roleRepo.saveAndFlush(Role.builder()
                            .name(normalizedRoleName)
                            .communityId(communityId)
                            .permissions(new java.util.HashSet<>())
                            .build()));
        } else {
            // Super-admin path (communityId == null): update the global template directly.
            role = roleRepo.findByNameIgnoreCaseAndCommunityIdIsNull(normalizedRoleName)
                    .orElseGet(() -> roleRepo.saveAndFlush(Role.builder()
                            .name(normalizedRoleName)
                            .permissions(new java.util.HashSet<>())
                            .build()));
        }

        // ── 2. Remove existing role-level permission rows ─────────────────────────────
        role.getPermissions().removeIf(rp -> rp.getUser() == null);
        roleRepo.saveAndFlush(role);

        // ── 3. Add the updated permissions ────────────────────────────────────────────
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        permissions.stream()
                .filter(p -> p != null && !p.trim().isEmpty())
                .filter(seen::add)
                .forEach(p -> role.getPermissions().add(
                        RolePermission.builder()
                                .role(normalizedRoleName)
                                .roleEntity(role)
                                .permissionKey(p)
                                .build()
                ));

        roleRepo.save(role);
        // Assigning a role used to copy its permissions onto the account, which hid later changes to the role.
        followingTheirRoles.forEach(rolePermissionRepo::deleteByUserId);
        followingTheirRoles.forEach(this::evictUserOverridesCache);
        rolePermsCache.clear();
        userOverridesCache.clear();

        List<String> fallback = seen.isEmpty() ? withoutOwnSettings(normalizedRoleName, communityId) : List.of();
        if (fallback.isEmpty()) {
            roleHistory.permissionsChanged(communityId, normalizedRoleName, before, seen);
        } else {
            roleHistory.permissionsReset(communityId, normalizedRoleName, before, fallback);
        }
        auditService.record(
                AuditAction.PERMISSION_CHANGED,
                AuditModule.ADMIN,
                "Role", normalizedRoleName,
                null,
                "permissions=" + seen.size() + " (role-level, community=" + communityId + ")");
    }

    @Override
    @Transactional
    public void updateUserPermissions(Long userId, String role, List<String> permissions, Long callerCommunityId) {
        AccessRules.requirePermissionNames(permissions);
        AppUser user = appUserRepo.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));

        // Prevent cross-community permission tampering: non-SUPER_ADMIN callers may only
        // modify users in their own community.
        if (callerCommunityId != null) {
            Long targetCommunityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
            if (!callerCommunityId.equals(targetCommunityId) || user.isAwayFrom(callerCommunityId)) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "Cannot modify permissions for a user in a different community.");
            }
        }

        List<String> before = rolePermissionRepo.findByUserId(userId).stream().map(RolePermission::getPermissionKey).toList();
        rolePermissionRepo.deleteByUserId(userId);

        // De-duplicate permission keys while preserving encounter order.
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        List<RolePermission> entities = permissions.stream()
                .filter(p -> p != null && !p.trim().isEmpty())
                .filter(seen::add)   // retains only first occurrence of each key
                .map(p -> RolePermission.builder()
                        .role(role.toUpperCase())
                        .roleEntity(user.getRoleEntity())
                        .permissionKey(p)
                        .user(user)
                        .build())
                .toList();

        // Saving exactly what the roles already give is not a personal grant: keep following the roles.
        boolean personal = !repeatsItsRoles(user, seen);
        if (personal) {
            rolePermissionRepo.saveAll(entities);
        }
        rolePermsCache.clear();
        evictUserOverridesCache(userId);
        roleHistory.personPermissionsChanged(user, before, personal ? seen : List.of());
        auditService.record(
                com.manacommunity.api.security.AuditAction.PERMISSION_CHANGED,
                com.manacommunity.api.security.AuditModule.ADMIN,
                "AppUser", String.valueOf(userId),
                null,
                personal
                        ? "permissions=" + entities.size() + " (user-level override, role=" + role + ")"
                        : "follows its roles (role=" + role + ")");
    }

    @Override
    @Transactional
    public void rolesReassigned(Long userId, String previousRoles, String newRoles) {
        List<String> personal = rolePermissionRepo.findByUserId(userId).stream().map(RolePermission::getPermissionKey).toList();
        rolePermissionRepo.deleteByUserId(userId);
        evictUserOverridesCache(userId);
        appUserRepo.findById(userId).ifPresent(person -> {
            roleHistory.personRolesChanged(person, previousRoles, newRoles);
            roleHistory.personPermissionsChanged(person, personal, List.of());
        });
        auditService.record(AuditAction.ROLE_CHANGED, AuditModule.ADMIN, "AppUser", String.valueOf(userId),
                previousRoles, newRoles);
    }

    private List<Long> holdersWhoseGrantsOnlyRepeatTheirRoles(String roleName, Long communityId) {
        Map<AppUser, java.util.Set<String>> grants = rolePermissionRepo
                .findPersonalGrantsOfHolders(roleName, communityId).stream()
                .collect(Collectors.groupingBy(RolePermission::getUser,
                        Collectors.mapping(RolePermission::getPermissionKey, Collectors.toSet())));
        return grants.entrySet().stream()
                .filter(held -> repeatsItsRoles(held.getKey(), held.getValue()))
                .map(held -> held.getKey().getId())
                .toList();
    }

    /**
     * Whether these permissions are exactly what the account's roles are stored as giving it at home, so that a
     * personal copy adds nothing. A role with no stored permissions falls back to built-in ones that
     * PermissionCheckService does not know, so an account holding such a role keeps its copy.
     */
    private boolean repeatsItsRoles(AppUser user, java.util.Set<String> permissions) {
        Long home = user.getRoleCommunityId() != null ? user.getRoleCommunityId()
                : (user.getCommunity() != null ? user.getCommunity().getId() : null);
        Map<String, List<String>> stored = getAllRolePermissions(home);
        java.util.Set<String> fromRoles = new java.util.HashSet<>();
        for (String roleName : heldRoleNames(user)) {
            List<String> ofRole = stored.get(roleName);
            if (ofRole == null || ofRole.isEmpty()) {
                return false;
            }
            fromRoles.addAll(ofRole);
        }
        return fromRoles.equals(permissions);
    }

    private static java.util.Set<String> heldRoleNames(AppUser user) {
        java.util.Set<String> roleNames = new java.util.LinkedHashSet<>();
        if (user.getUserRoles() != null) {
            user.getUserRoles().stream()
                    .filter(r -> r != null && r.getName() != null)
                    .forEach(r -> roleNames.add(r.getName().toUpperCase()));
        }
        addRoleNames(roleNames, user.accountRole());
        return roleNames;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> getUserPermissions(Long userId) {
        return rolePermissionRepo.findByUserId(userId).stream()
                .map(RolePermission::getPermissionKey)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> getEffectivePermissionsForUser(AppUser user) {
        Long defaultCommunityId = (user != null && user.getCommunity() != null)
                ? user.getCommunity().getId()
                : null;
        return getEffectivePermissionsForUser(user, defaultCommunityId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> getEffectivePermissionsForUser(AppUser user, Long activeCommunityId) {
        if (user == null || user.getId() == null) {
            return java.util.Collections.emptyList();
        }

        Long communityId = activeCommunityId != null
                ? activeCommunityId
                : (user.getCommunity() != null ? user.getCommunity().getId() : null);
        boolean away = user.isAwayFrom(communityId) && !user.hasRole("SUPER_ADMIN");

        // 1. User-specific override rows take highest priority (cached L1 + optional Redis).
        //    They are granted to the account, so they stay in the society its roles are held in.
        if (!away) {
            List<String> userOverrides = resolveCachedUserOverrides(user.getId());
            if (!userOverrides.isEmpty()) {
                // A role held until a date comes on top of them for as long as it lasts.
                java.util.Set<String> all = new java.util.LinkedHashSet<>(userOverrides);
                all.addAll(permissionsOfRoles(new java.util.LinkedHashSet<>(user.temporaryRolesIn(communityId)), communityId));
                return java.util.List.copyOf(all);
            }
        }

        // 2. The roles that apply in this society
        java.util.Set<String> roleNames = new java.util.LinkedHashSet<>();
        if (away) {
            if (membershipService != null) {
                roleNames.addAll(membershipService.resolveRolesForCommunity(user, communityId));
            }
            addRoleNames(roleNames, user.rolesIn(communityId));
        } else {
            roleNames.addAll(heldRoleNames(user));
            roleNames.addAll(user.temporaryRolesIn(communityId));
        }

        // 3. Their permissions, as this society has set them up
        return java.util.List.copyOf(permissionsOfRoles(roleNames, communityId));
    }

    private java.util.Set<String> permissionsOfRoles(java.util.Set<String> roleNames, Long communityId) {
        Map<String, List<String>> activeRolePerms = getAllRolePermissions(communityId);
        java.util.Set<String> effective = new java.util.LinkedHashSet<>();
        for (String roleName : roleNames) {
            List<String> rolePerms = activeRolePerms.get(roleName);
            if (rolePerms == null || rolePerms.isEmpty()) {
                rolePerms = com.manacommunity.api.constants.PermissionConstants.getPermissionsForRole(roleName);
            }
            if (rolePerms != null) {
                effective.addAll(rolePerms);
            }
        }

        return effective;
    }

    private static void addRoleNames(java.util.Set<String> into, String commaSeparated) {
        if (commaSeparated == null) return;
        for (String name : commaSeparated.split(",")) {
            String trimmed = name.trim().toUpperCase();
            if (!trimmed.isEmpty()) {
                into.add(trimmed);
            }
        }
    }

    private List<String> resolveCachedUserOverrides(Long userId) {
        if (authCacheEnabled) {
            long now = System.currentTimeMillis();
            CachedUserOverrides local = userOverridesCache.get(userId);
            if (local != null && (now - local.timestamp()) < ROLE_PERMS_CACHE_TTL_MS) {
                return local.permissions();
            }

            if (redisTemplate != null) {
                String redisKey = USER_OVERRIDES_REDIS_PREFIX + userId;
                try {
                    String raw = redisTemplate.opsForValue().get(redisKey);
                    if (raw != null) {
                        List<String> parsed = NONE_SENTINEL.equals(raw) || raw.isEmpty()
                                ? List.of()
                                : Arrays.asList(raw.split(","));
                        userOverridesCache.put(userId, new CachedUserOverrides(now, parsed));
                        return parsed;
                    }
                } catch (Exception e) {
                    log.debug("Redis read failed for {}: {}", redisKey, e.getMessage());
                }
            }
        }

        List<String> dbOverrides = rolePermissionRepo.findByUserId(userId).stream()
                .map(RolePermission::getPermissionKey)
                .filter(k -> k != null && !k.isBlank())
                .distinct()
                .toList();

        if (authCacheEnabled) {
            long now = System.currentTimeMillis();
            userOverridesCache.put(userId, new CachedUserOverrides(now, dbOverrides));
            if (redisTemplate != null) {
                String redisKey = USER_OVERRIDES_REDIS_PREFIX + userId;
                try {
                    String serialized = dbOverrides.isEmpty() ? NONE_SENTINEL : String.join(",", dbOverrides);
                    redisTemplate.opsForValue().set(redisKey, serialized, Duration.ofMillis(ROLE_PERMS_CACHE_TTL_MS));
                } catch (Exception e) {
                    log.debug("Redis write failed for {}: {}", redisKey, e.getMessage());
                }
            }
        }
        return dbOverrides;
    }

    private void evictUserOverridesCache(Long userId) {
        if (userId == null) return;
        userOverridesCache.remove(userId);
        if (redisTemplate != null) {
            try {
                redisTemplate.delete(USER_OVERRIDES_REDIS_PREFIX + userId);
            } catch (Exception e) {
                log.debug("Redis delete failed for userOverrides userId={}: {}", userId, e.getMessage());
            }
        }
    }
}
