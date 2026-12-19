package com.manacommunity.api.education.service;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.education.security.EducationPermissionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Shared tenant/role helpers for the P0 gap services (discipline, PTM, complaints, reports, attendance approvals).
 * Mirrors the rules already used by {@link EducationAcademicOperationsService} so behaviour stays consistent.
 */
@Component
public class EducationAccessSupport {
    public static final Set<String> ADMIN_ROLES = Set.of("OWNER", "ADMIN", "PRINCIPAL");

    private final JdbcTemplate jdbc;
    private final EducationPermissionService permissions;

    @Autowired
    public EducationAccessSupport(JdbcTemplate jdbc, EducationPermissionService permissions) {
        this.jdbc = jdbc;
        this.permissions = permissions;
    }

    /** For code and tests that build the helper by hand; it gets its own permission resolver. */
    public EducationAccessSupport(JdbcTemplate jdbc) {
        this(jdbc, new EducationPermissionService(jdbc));
    }

    public EducationPermissionService permissions() {
        return permissions;
    }

    /** True when the person holds the permission through any of their roles (administrators and super admins hold all). */
    public boolean has(UserPrincipal p, long institutionId, EducationPermission permission) {
        return permissions.has(p, institutionId, permission);
    }

    public void require(UserPrincipal p, long institutionId, EducationPermission permission) {
        permissions.require(p, institutionId, permission);
    }

    public long community(UserPrincipal p) {
        if (p == null || p.getCommunityId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Active community context is required");
        }
        return p.getCommunityId();
    }

    public long user(UserPrincipal p) {
        if (p == null || p.getId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return p.getId();
    }

    public boolean superAdmin(UserPrincipal p) {
        return p != null && p.getAuthorities() != null && p.getAuthorities().stream()
                .anyMatch(a -> Set.of("ROLE_SUPER_ADMIN", "SUPER_ADMIN").contains(a.getAuthority().toUpperCase(Locale.ROOT)));
    }

    /** Active institution membership role, or null when the caller is not an active member. */
    public String roleOrNull(UserPrincipal p, long institutionId) {
        List<String> roles = jdbc.queryForList(
                "SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",
                String.class, institutionId, community(p), user(p));
        return roles.isEmpty() ? null : roles.get(0);
    }

    public boolean isAdmin(UserPrincipal p, long institutionId) {
        if (superAdmin(p)) return true;
        String role = roleOrNull(p, institutionId);
        return role != null && ADMIN_ROLES.contains(role);
    }

    public void requireAdmin(UserPrincipal p, long institutionId) {
        if (!isAdmin(p, institutionId)) {
            throw forbidden("Institution administrator role is required");
        }
    }

    /** True for administrators or an active member holding one of the extra roles. */
    public boolean hasRole(UserPrincipal p, long institutionId, String... extraRoles) {
        if (isAdmin(p, institutionId)) return true;
        String role = roleOrNull(p, institutionId);
        return role != null && Set.of(extraRoles).contains(role);
    }

    /** Requires an administrator or an active member holding one of the extra roles. */
    public void requireRoles(UserPrincipal p, long institutionId, String... extraRoles) {
        if (!hasRole(p, institutionId, extraRoles)) {
            throw forbidden("Administrator or " + String.join("/", extraRoles) + " role is required");
        }
    }

    /** True when the user is an active guardian of at least one student of the institution. */
    public boolean hasGuardianLink(long institutionId, long communityId, long userId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND guardian_user_id=? AND status='ACTIVE'",
                Integer.class, institutionId, communityId, userId);
        return n != null && n > 0;
    }

    public boolean isTeacher(UserPrincipal p, long institutionId) {
        return "TEACHER".equals(roleOrNull(p, institutionId));
    }

    public void requireAdminOrTeacher(UserPrincipal p, long institutionId) {
        if (!isAdmin(p, institutionId) && !isTeacher(p, institutionId)) {
            throw forbidden("Administrator or teacher membership is required");
        }
    }

    /** True when the caller is an active guardian with portal access for the given student. */
    public boolean isGuardianOf(UserPrincipal p, long institutionId, long studentId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND student_id=? AND guardian_user_id=? AND status='ACTIVE' AND portal_access=TRUE",
                Integer.class, institutionId, community(p), studentId, user(p));
        return n != null && n > 0;
    }

    /** True when the teacher is actively allocated to the section the student is enrolled in. */
    public boolean teacherTeachesStudent(UserPrincipal p, long institutionId, long studentId) {
        if (has(p, institutionId, EducationPermission.ACADEMIC_VIEW_ALL)) return true;
        Integer classTeacher = jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_student_enrollments e JOIN manacommunity.education_sections s ON s.id=e.section_id AND s.institution_id=e.institution_id AND s.community_id=e.community_id "
                        + "WHERE e.institution_id=? AND e.community_id=? AND e.student_id=? AND e.status='ACTIVE' AND s.class_teacher_user_id=?",
                Integer.class, institutionId, community(p), studentId, user(p));
        if (classTeacher != null && classTeacher > 0) return true;
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_student_enrollments e "
                        + "JOIN manacommunity.education_teacher_allocations a ON a.section_id=e.section_id AND a.academic_year_id=e.academic_year_id "
                        + "AND a.institution_id=e.institution_id AND a.community_id=e.community_id "
                        + "WHERE e.institution_id=? AND e.community_id=? AND e.student_id=? AND e.status='ACTIVE' AND a.teacher_user_id=? AND a.active=TRUE",
                Integer.class, institutionId, community(p), studentId, user(p));
        return n != null && n > 0;
    }

    public void requireStudent(long institutionId, long communityId, long studentId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",
                Integer.class, studentId, institutionId, communityId);
        if (n == null || n == 0) throw notFound("Student not found");
    }

    /** Active administrators (owner/admin/principal) of an institution, used for escalations and approvals. */
    public List<Long> administratorIds(long institutionId, long communityId) {
        return jdbc.queryForList(
                "SELECT DISTINCT user_id FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND status='ACTIVE' AND role IN ('OWNER','ADMIN','PRINCIPAL')",
                Long.class, institutionId, communityId);
    }

    /** Persists an in-app education notification for a single user (same table the parent/student inbox reads). */
    public void notifyUser(long institutionId, long communityId, long recipientUserId, String type, String title, String body, String refType, Long refId) {
        jdbc.update(
                "INSERT INTO manacommunity.education_notifications(institution_id,community_id,recipient_user_id,notification_type,title,body,reference_type,reference_id) VALUES (?,?,?,?,?,?,?,?)",
                institutionId, communityId, recipientUserId, type, truncate(title, 180), truncate(body, 1200), refType, refId);
    }

    public Map<String, Object> one(String sql, Object... args) {
        try {
            return jdbc.queryForMap(sql, args);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            throw notFound("Education record not found");
        }
    }

    public static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    public static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    public static ResponseStatusException forbidden(String message) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }

    public static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    public static String requiredText(Map<String, Object> body, String key, int max) {
        Object v = body == null ? null : body.get(key);
        if (v == null || v.toString().isBlank()) throw bad(key + " is required");
        String s = v.toString().trim();
        if (s.length() > max) throw bad(key + " must be at most " + max + " characters");
        return s;
    }

    public static String optionalText(Map<String, Object> body, String key, int max) {
        Object v = body == null ? null : body.get(key);
        if (v == null || v.toString().isBlank()) return null;
        String s = v.toString().trim();
        if (s.length() > max) throw bad(key + " must be at most " + max + " characters");
        return s;
    }

    public static Long optionalLong(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null || v.toString().isBlank() ? null : requiredLong(body, key);
    }

    public static String upper(Map<String, Object> body, String key, String fallback) {
        Object v = body == null ? null : body.get(key);
        return v == null || v.toString().isBlank() ? fallback : v.toString().trim().toUpperCase(Locale.ROOT);
    }

    public static java.time.LocalDate requiredDate(Map<String, Object> body, String key) {
        java.time.LocalDate d = optionalDate(body, key);
        if (d == null) throw bad(key + " is required (YYYY-MM-DD)");
        return d;
    }

    public static java.time.LocalDate optionalDate(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        if (v == null || v.toString().isBlank()) return null;
        try {
            return java.time.LocalDate.parse(v.toString().trim());
        } catch (Exception e) {
            throw bad(key + " must be YYYY-MM-DD");
        }
    }

    public static java.math.BigDecimal optionalDecimal(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        if (v == null || v.toString().isBlank()) return null;
        try {
            return new java.math.BigDecimal(v.toString().trim()).setScale(2, java.math.RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            throw bad(key + " must be numeric");
        }
    }

    public static java.math.BigDecimal requiredDecimal(Map<String, Object> body, String key) {
        java.math.BigDecimal d = optionalDecimal(body, key);
        if (d == null) throw bad(key + " is required");
        return d;
    }

    public static long requiredLong(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        if (v instanceof Number n) return n.longValue();
        if (v != null) {
            try {
                return Long.parseLong(v.toString().trim());
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        throw bad(key + " is required and must be numeric");
    }
}
