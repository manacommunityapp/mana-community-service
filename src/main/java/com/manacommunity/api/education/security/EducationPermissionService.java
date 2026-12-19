package com.manacommunity.api.education.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves what a person may do in an institution from their roles, the institution's permission matrix, and their campus scope.
 *
 * <p>Roles = the primary role on the member row + extra roles in {@code education_member_roles} + CLASS_TEACHER when the person is the
 * class teacher of a section. OWNER, PRINCIPAL and ADMIN always hold every permission and cannot be edited, so an institution can never
 * lock itself out. Super admins hold everything.
 */
@Service
public class EducationPermissionService {
    private static final long MATRIX_TTL_MS = 10_000L;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<Long, CachedMatrix> matrixCache = new ConcurrentHashMap<>();

    private record CachedMatrix(Map<String, Set<EducationPermission>> byRole, long loadedAt) {}

    public EducationPermissionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ================================================================== resolution

    public Set<EducationRole> roles(UserPrincipal actor, long institutionId) {
        if (actor == null || actor.getId() == null || actor.getCommunityId() == null) return EnumSet.noneOf(EducationRole.class);
        return cached("roles." + institutionId + "." + actor.getCommunityId() + "." + actor.getId(), () -> loadRoles(actor, institutionId));
    }

    private Set<EducationRole> loadRoles(UserPrincipal actor, long institutionId) {
        Set<EducationRole> out = EnumSet.noneOf(EducationRole.class);
        if (actor == null || actor.getId() == null || actor.getCommunityId() == null) return out;
        long cid = actor.getCommunityId();
        long uid = actor.getId();
        List<String> primary = jdbc.queryForList("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",
                String.class, institutionId, cid, uid);
        if (primary.isEmpty()) return out;
        EducationRole.parse(primary.get(0)).ifPresent(out::add);
        for (String code : jdbc.queryForList("SELECT role_code FROM manacommunity.education_member_roles WHERE institution_id=? AND community_id=? AND user_id=?", String.class, institutionId, cid, uid)) {
            EducationRole.parse(code).ifPresent(out::add);
        }
        Integer classTeacher = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_sections WHERE institution_id=? AND community_id=? AND class_teacher_user_id=? AND active=TRUE",
                Integer.class, institutionId, cid, uid);
        if (classTeacher != null && classTeacher > 0) out.add(EducationRole.CLASS_TEACHER);
        return out;
    }

    public Set<EducationPermission> permissions(UserPrincipal actor, long institutionId) {
        if (actor == null || actor.getId() == null || actor.getCommunityId() == null) return isSuperAdmin(actor) ? EnumSet.allOf(EducationPermission.class) : EnumSet.noneOf(EducationPermission.class);
        return cached("permissions." + institutionId + "." + actor.getCommunityId() + "." + actor.getId(), () -> loadPermissions(actor, institutionId));
    }

    private Set<EducationPermission> loadPermissions(UserPrincipal actor, long institutionId) {
        if (isSuperAdmin(actor)) return EnumSet.allOf(EducationPermission.class);
        Set<EducationRole> roles = roles(actor, institutionId);
        Set<EducationPermission> out = EnumSet.noneOf(EducationPermission.class);
        if (roles.isEmpty()) return out;
        Map<String, Set<EducationPermission>> matrix = null;
        for (EducationRole r : roles) {
            if (r.administrator()) return EnumSet.allOf(EducationPermission.class);
            if (matrix == null) matrix = matrix(institutionId, actor.getCommunityId());
            out.addAll(matrix.getOrDefault(r.name(), Set.of()));
        }
        return out;
    }

    /** Permissions of another member (not the caller); used to check who may be named for a task, such as hosting meetings. */
    public Set<EducationPermission> permissionsForUser(long institutionId, long cid, long userId) {
        Set<EducationRole> roles = rolesOfUser(institutionId, cid, userId);
        Set<EducationPermission> out = EnumSet.noneOf(EducationPermission.class);
        if (roles.isEmpty()) return out;
        Map<String, Set<EducationPermission>> matrix = null;
        for (EducationRole r : roles) {
            if (r.administrator()) return EnumSet.allOf(EducationPermission.class);
            if (matrix == null) matrix = matrix(institutionId, cid);
            out.addAll(matrix.getOrDefault(r.name(), Set.of()));
        }
        return out;
    }

    public boolean has(UserPrincipal actor, long institutionId, EducationPermission permission) {
        return permissions(actor, institutionId).contains(permission);
    }

    public void require(UserPrincipal actor, long institutionId, EducationPermission permission) {
        if (!has(actor, institutionId, permission)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Permission required: " + permission.label());
        }
    }

    public boolean isAdministrator(UserPrincipal actor, long institutionId) {
        return isSuperAdmin(actor) || roles(actor, institutionId).stream().anyMatch(EducationRole::administrator);
    }

    /** Campuses the person works at; an empty set means every campus. */
    public Set<Long> branchScope(UserPrincipal actor, long institutionId) {
        if (actor == null || actor.getId() == null || actor.getCommunityId() == null) return Set.of();
        return cached("branches." + institutionId + "." + actor.getCommunityId() + "." + actor.getId(), () -> loadBranchScope(actor, institutionId));
    }

    private Set<Long> loadBranchScope(UserPrincipal actor, long institutionId) {
        if (actor == null || actor.getId() == null || actor.getCommunityId() == null || isSuperAdmin(actor)) return Set.of();
        return new LinkedHashSet<>(jdbc.queryForList("SELECT branch_id FROM manacommunity.education_member_branches WHERE institution_id=? AND community_id=? AND user_id=?",
                Long.class, institutionId, actor.getCommunityId(), actor.getId()));
    }

    /** The caller's own roles, permissions and campus scope, for the client to show or hide controls (the server still enforces everything). */
    public Map<String, Object> myAccess(UserPrincipal actor, long institutionId) {
        requireInstitutionMember(actor, institutionId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("roles", roles(actor, institutionId).stream().map(Enum::name).sorted().toList());
        out.put("permissions", permissions(actor, institutionId).stream().map(Enum::name).sorted().toList());
        out.put("branchIds", branchScope(actor, institutionId));
        out.put("administrator", isAdministrator(actor, institutionId));
        return out;
    }

    // ================================================================== per-request cache

    private static final String CACHE_PREFIX = "education.access.";

    /**
     * Within one web request a person's roles, permissions and campus scope cannot change except through this service, so they are looked up
     * once and reused by every check the request makes. Outside a request (schedulers, tests) nothing is cached. Every method here that
     * changes access clears the request's entries.
     */
    @SuppressWarnings("unchecked")
    private <T> T cached(String key, java.util.function.Supplier<T> loader) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request == null) return loader.get();
        Object hit = request.getAttribute(CACHE_PREFIX + key, RequestAttributes.SCOPE_REQUEST);
        if (hit != null) return (T) hit;
        T value = loader.get();
        request.setAttribute(CACHE_PREFIX + key, value, RequestAttributes.SCOPE_REQUEST);
        return value;
    }

    private void clearRequestCache() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request == null) return;
        for (String name : request.getAttributeNames(RequestAttributes.SCOPE_REQUEST)) {
            if (name.startsWith(CACHE_PREFIX)) request.removeAttribute(name, RequestAttributes.SCOPE_REQUEST);
        }
    }

    // ================================================================== matrix

    private Map<String, Set<EducationPermission>> matrix(long institutionId, long cid) {
        CachedMatrix cached = matrixCache.get(institutionId);
        long now = System.currentTimeMillis();
        if (cached != null && now - cached.loadedAt() < MATRIX_TTL_MS) return cached.byRole();
        ensureSeeded(institutionId, cid);
        Map<String, Set<EducationPermission>> byRole = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbc.queryForList("SELECT role_code, permission FROM manacommunity.education_role_permissions WHERE institution_id=? AND community_id=?", institutionId, cid)) {
            try {
                byRole.computeIfAbsent(String.valueOf(row.get("role_code")), k -> EnumSet.noneOf(EducationPermission.class)).add(EducationPermission.valueOf(String.valueOf(row.get("permission"))));
            } catch (IllegalArgumentException ignored) {
                // a permission removed from the catalogue in a later release is simply ignored
            }
        }
        matrixCache.put(institutionId, new CachedMatrix(byRole, now));
        return byRole;
    }

    /** Writes the default matrix once. Permission rows go in first and the marker row last, so a reader that sees the marker sees every row. */
    private void ensureSeeded(long institutionId, long cid) {
        Integer seeded = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_permission_matrix WHERE institution_id=? AND community_id=?", Integer.class, institutionId, cid);
        if (seeded != null && seeded > 0) return;
        for (EducationRole role : EducationRole.values()) {
            if (role.administrator()) continue;
            for (EducationPermission p : role.defaults()) insertPermission(institutionId, cid, role.name(), p);
        }
        jdbc.update("INSERT INTO manacommunity.education_permission_matrix(institution_id,community_id) VALUES (?,?) ON CONFLICT (institution_id) DO NOTHING", institutionId, cid);
    }

    private void insertPermission(long institutionId, long cid, String role, EducationPermission p) {
        jdbc.update("INSERT INTO manacommunity.education_role_permissions(institution_id,community_id,role_code,permission) VALUES (?,?,?,?) ON CONFLICT DO NOTHING", institutionId, cid, role, p.name());
    }

    /** The catalogue, the matrix and each role's description, for the role editor. */
    @Transactional
    public Map<String, Object> catalogue(UserPrincipal actor, long institutionId) {
        long cid = community(actor);
        requireInstitutionMember(actor, institutionId);
        Map<String, Set<EducationPermission>> matrix = matrix(institutionId, cid);
        List<Map<String, Object>> permissions = new ArrayList<>();
        for (EducationPermission p : EducationPermission.values()) {
            permissions.add(Map.of("code", p.name(), "group", p.group(), "label", p.label(), "adminOnly", p.adminOnly()));
        }
        List<Map<String, Object>> roles = new ArrayList<>();
        for (EducationRole r : EducationRole.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", r.name());
            m.put("title", r.title());
            m.put("description", r.description());
            m.put("administrator", r.administrator());
            m.put("editable", !r.administrator());
            Set<EducationPermission> granted = r.administrator() ? EnumSet.allOf(EducationPermission.class) : matrix.getOrDefault(r.name(), Set.of());
            m.put("permissions", granted.stream().map(Enum::name).sorted().toList());
            m.put("matchesDefault", r.administrator() || granted.equals(r.defaults()));
            roles.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("permissions", permissions);
        out.put("roles", roles);
        return out;
    }

    @Transactional
    public Map<String, Object> setRolePermissions(UserPrincipal actor, long institutionId, String roleCode, List<String> permissionCodes) {
        long cid = community(actor);
        require(actor, institutionId, EducationPermission.ROLES_MANAGE);
        EducationRole role = EducationRole.parse(roleCode).orElseThrow(() -> bad("Unknown role"));
        if (role.administrator()) throw bad(role.title() + " always has every permission and cannot be edited");
        Set<EducationPermission> next = EnumSet.noneOf(EducationPermission.class);
        for (String code : permissionCodes) {
            EducationPermission p;
            try {
                p = EducationPermission.valueOf(code.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw bad("Unknown permission: " + code);
            }
            if (p.adminOnly()) throw bad(p.label() + " can only be held by Owner, Principal or Administrator");
            next.add(p);
        }
        ensureSeeded(institutionId, cid);
        Set<EducationPermission> before = matrix(institutionId, cid).getOrDefault(role.name(), Set.of());
        jdbc.update("DELETE FROM manacommunity.education_role_permissions WHERE institution_id=? AND community_id=? AND role_code=?", institutionId, cid, role.name());
        for (EducationPermission p : next) insertPermission(institutionId, cid, role.name(), p);
        matrixCache.remove(institutionId);
        Set<EducationPermission> added = EnumSet.noneOf(EducationPermission.class);
        added.addAll(next);
        added.removeAll(before);
        Set<EducationPermission> removed = EnumSet.noneOf(EducationPermission.class);
        removed.addAll(before);
        removed.removeAll(next);
        clearRequestCache();
        audit(institutionId, cid, actor.getId(), null, "MATRIX_CHANGED", Map.of("role", role.name(), "added", names(added), "removed", names(removed)));
        return Map.of("role", role.name(), "added", names(added), "removed", names(removed));
    }

    @Transactional
    public Map<String, Object> resetRolePermissions(UserPrincipal actor, long institutionId, String roleCode) {
        EducationRole role = EducationRole.parse(roleCode).orElseThrow(() -> bad("Unknown role"));
        return setRolePermissions(actor, institutionId, role.name(), role.defaults().stream().map(Enum::name).toList());
    }

    // ================================================================== members: roles, campus, class teacher

    /** Replaces the person's roles. The stored primary role is recomputed so the older modules keep working. */
    @Transactional
    public Map<String, Object> assignRoles(UserPrincipal actor, long institutionId, long userId, List<String> roleCodes) {
        long cid = community(actor);
        require(actor, institutionId, EducationPermission.MEMBERS_MANAGE);
        if (roleCodes == null || roleCodes.isEmpty()) throw bad("At least one role is required");
        Set<EducationRole> next = EnumSet.noneOf(EducationRole.class);
        for (String code : roleCodes) next.add(EducationRole.parse(code).orElseThrow(() -> bad("Unknown role: " + code)));
        boolean actorIsOwner = isSuperAdmin(actor) || roles(actor, institutionId).contains(EducationRole.OWNER);
        if (next.contains(EducationRole.OWNER) && !actorIsOwner) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an owner can assign the Owner role");
        List<Map<String, Object>> member = jdbc.queryForList("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE' FOR UPDATE", institutionId, cid, userId);
        if (member.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Active member not found");
        Set<EducationRole> current = rolesOfUser(institutionId, cid, userId);
        boolean wasAdmin = current.stream().anyMatch(EducationRole::administrator);
        boolean willBeAdmin = next.stream().anyMatch(EducationRole::administrator);
        if (wasAdmin && !willBeAdmin && otherAdministrators(institutionId, cid, userId) == 0) throw bad("This is the last administrator; assign another Owner, Principal or Administrator first");
        if (current.contains(EducationRole.OWNER) && !next.contains(EducationRole.OWNER) && !actorIsOwner) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an owner can remove the Owner role");
        String primary = EducationRole.primaryLegacyRole(next);
        jdbc.update("UPDATE manacommunity.education_institution_members SET role=?,updated_at=NOW() WHERE institution_id=? AND community_id=? AND user_id=?", primary, institutionId, cid, userId);
        jdbc.update("DELETE FROM manacommunity.education_member_roles WHERE institution_id=? AND community_id=? AND user_id=?", institutionId, cid, userId);
        for (EducationRole r : next) {
            jdbc.update("INSERT INTO manacommunity.education_member_roles(institution_id,community_id,user_id,role_code,assigned_by) VALUES (?,?,?,?,?)", institutionId, cid, userId, r.name(), actor.getId());
        }
        clearRequestCache();
        audit(institutionId, cid, actor.getId(), userId, "ROLES_CHANGED", Map.of("from", current.stream().map(Enum::name).sorted().toList(), "to", next.stream().map(Enum::name).sorted().toList(), "primary", primary));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", userId);
        out.put("roles", next.stream().map(Enum::name).sorted().toList());
        out.put("primaryRole", primary);
        return out;
    }

    @Transactional
    public Map<String, Object> setBranchScope(UserPrincipal actor, long institutionId, long userId, List<Long> branchIds) {
        long cid = community(actor);
        require(actor, institutionId, EducationPermission.ROLES_MANAGE);
        Integer member = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=?", Integer.class, institutionId, cid, userId);
        if (member == null || member == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Member not found");
        Set<Long> unique = new LinkedHashSet<>(branchIds == null ? List.of() : branchIds);
        for (Long b : unique) {
            Integer ok = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_branches WHERE id=? AND institution_id=? AND community_id=?", Integer.class, b, institutionId, cid);
            if (ok == null || ok == 0) throw bad("Branch " + b + " does not belong to this institution");
        }
        Set<Long> before = new LinkedHashSet<>(jdbc.queryForList("SELECT branch_id FROM manacommunity.education_member_branches WHERE institution_id=? AND community_id=? AND user_id=?", Long.class, institutionId, cid, userId));
        jdbc.update("DELETE FROM manacommunity.education_member_branches WHERE institution_id=? AND community_id=? AND user_id=?", institutionId, cid, userId);
        for (Long b : unique) jdbc.update("INSERT INTO manacommunity.education_member_branches(institution_id,community_id,user_id,branch_id) VALUES (?,?,?,?)", institutionId, cid, userId, b);
        clearRequestCache();
        audit(institutionId, cid, actor.getId(), userId, "CAMPUS_SCOPE_CHANGED", Map.of("from", before, "to", unique));
        return Map.of("userId", userId, "branchIds", unique, "allCampuses", unique.isEmpty());
    }

    @Transactional
    public Map<String, Object> setClassTeacher(UserPrincipal actor, long institutionId, long sectionId, Long userId) {
        long cid = community(actor);
        require(actor, institutionId, EducationPermission.ROLES_MANAGE);
        List<Map<String, Object>> section = jdbc.queryForList("SELECT class_teacher_user_id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=?", sectionId, institutionId, cid);
        if (section.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Section not found");
        if (userId != null) {
            Set<EducationRole> r = rolesOfUser(institutionId, cid, userId);
            if (r.isEmpty() || r.stream().noneMatch(x -> x == EducationRole.TEACHER || x == EducationRole.CLASS_TEACHER || x == EducationRole.COORDINATOR || x.administrator())) {
                throw bad("The class teacher must be an active teaching member of this institution");
            }
        }
        jdbc.update("UPDATE manacommunity.education_sections SET class_teacher_user_id=? WHERE id=? AND community_id=?", userId, sectionId, cid);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("sectionId", sectionId);
        detail.put("from", section.get(0).get("class_teacher_user_id"));
        detail.put("to", userId);
        clearRequestCache();
        audit(institutionId, cid, actor.getId(), userId, "CLASS_TEACHER_CHANGED", detail);
        return Map.of("sectionId", sectionId, "classTeacherUserId", userId == null ? "none" : userId);
    }

    /** Staff with their roles and campus scope, for the access screen. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> members(UserPrincipal actor, long institutionId) {
        long cid = community(actor);
        require(actor, institutionId, EducationPermission.MEMBERS_MANAGE);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT m.user_id, u.full_name, u.email, m.role AS primary_role, m.status FROM manacommunity.education_institution_members m JOIN manacommunity.app_user u ON u.id=m.user_id "
                        + "WHERE m.institution_id=? AND m.community_id=? ORDER BY u.full_name LIMIT 500", institutionId, cid);
        for (Map<String, Object> r : rows) {
            long uid = ((Number) r.get("user_id")).longValue();
            r.put("roles", rolesOfUser(institutionId, cid, uid).stream().map(Enum::name).sorted().toList());
            r.put("branch_ids", jdbc.queryForList("SELECT branch_id FROM manacommunity.education_member_branches WHERE institution_id=? AND community_id=? AND user_id=? ORDER BY branch_id", Long.class, institutionId, cid, uid));
        }
        return rows;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> auditLog(UserPrincipal actor, long institutionId) {
        long cid = community(actor);
        require(actor, institutionId, EducationPermission.ROLES_MANAGE);
        return jdbc.queryForList(
                "SELECT a.id, a.action, a.detail::text AS detail, a.created_at, au.full_name AS actor_name, tu.full_name AS target_name FROM manacommunity.education_role_audit a "
                        + "JOIN manacommunity.app_user au ON au.id=a.actor_user_id LEFT JOIN manacommunity.app_user tu ON tu.id=a.target_user_id "
                        + "WHERE a.institution_id=? AND a.community_id=? ORDER BY a.created_at DESC, a.id DESC LIMIT 200", institutionId, cid);
    }

    // ------------------------------------------------------------------ helpers

    private Set<EducationRole> rolesOfUser(long institutionId, long cid, long userId) {
        Set<EducationRole> out = EnumSet.noneOf(EducationRole.class);
        List<String> primary = jdbc.queryForList("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'", String.class, institutionId, cid, userId);
        if (primary.isEmpty()) return out;
        EducationRole.parse(primary.get(0)).ifPresent(out::add);
        for (String code : jdbc.queryForList("SELECT role_code FROM manacommunity.education_member_roles WHERE institution_id=? AND community_id=? AND user_id=?", String.class, institutionId, cid, userId)) {
            EducationRole.parse(code).ifPresent(out::add);
        }
        return out;
    }

    private int otherAdministrators(long institutionId, long cid, long excludingUserId) {
        int n = 0;
        for (Long uid : jdbc.queryForList("SELECT user_id FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND status='ACTIVE' AND user_id<>?", Long.class, institutionId, cid, excludingUserId)) {
            if (rolesOfUser(institutionId, cid, uid).stream().anyMatch(EducationRole::administrator)) n++;
        }
        return n;
    }

    private void requireInstitutionMember(UserPrincipal actor, long institutionId) {
        if (!isSuperAdmin(actor) && roles(actor, institutionId).isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Active institution membership is required");
    }

    private void audit(long institutionId, long cid, long actorId, Long targetId, String action, Map<String, Object> detail) {
        try {
            jdbc.update("INSERT INTO manacommunity.education_role_audit(institution_id,community_id,actor_user_id,target_user_id,action,detail) VALUES (?,?,?,?,?,?::jsonb)",
                    institutionId, cid, actorId, targetId, action, mapper.writeValueAsString(detail));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not record the access change", e);
        }
    }

    private static List<String> names(Set<EducationPermission> set) {
        return set.stream().map(Enum::name).sorted().toList();
    }

    private static long community(UserPrincipal actor) {
        if (actor == null || actor.getCommunityId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Active community context is required");
        if (actor.getId() == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        return actor.getCommunityId();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static boolean isSuperAdmin(UserPrincipal p) {
        return p != null && p.getAuthorities() != null && p.getAuthorities().stream()
                .anyMatch(a -> Set.of("ROLE_SUPER_ADMIN", "SUPER_ADMIN").contains(a.getAuthority().toUpperCase(Locale.ROOT)));
    }
}
