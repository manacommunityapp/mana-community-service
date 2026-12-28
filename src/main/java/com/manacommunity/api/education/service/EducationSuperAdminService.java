package com.manacommunity.api.education.service;

import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Cross-platform Education Super Admin governance:
 * - Platform-wide Education Overview & KPIs
 * - Global Institution Directory & Verification Queue
 * - Education Groups / School Chains / Trusts + consolidated group reporting
 * - Platform Module Marketplace Catalog (Tier 1 availability toggle)
 * - Institution SaaS Subscriptions & Plan Overrides
 */
@Service
@RequiredArgsConstructor
public class EducationSuperAdminService {
    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;

    private void requireSuperAdmin(UserPrincipal actor) {
        if (!access.superAdmin(actor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Super Admin role is required for Education platform governance");
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> overview(UserPrincipal actor) {
        requireSuperAdmin(actor);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalInstitutions", count("SELECT COUNT(*) FROM manacommunity.education_institutions"));
        out.put("verifiedInstitutions", count("SELECT COUNT(*) FROM manacommunity.education_institutions WHERE status = 'VERIFIED'"));
        out.put("pendingVerifications", count("SELECT COUNT(*) FROM manacommunity.education_verifications WHERE status IN ('SUBMITTED','PENDING','UNDER_REVIEW')"));
        out.put("totalGroups", count("SELECT COUNT(*) FROM manacommunity.education_groups WHERE status = 'ACTIVE'"));
        out.put("totalStudents", count("SELECT COUNT(*) FROM manacommunity.education_students"));
        out.put("activeSubscriptions", count("SELECT COUNT(*) FROM manacommunity.education_institution_subscriptions WHERE status = 'ACTIVE'"));
        out.put("enabledPlatformModules", count("SELECT COUNT(*) FROM manacommunity.education_platform_module_catalog WHERE platform_enabled = TRUE"));
        out.put("totalPlatformModules", count("SELECT COUNT(*) FROM manacommunity.education_platform_module_catalog"));
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> directory(UserPrincipal actor, String status, String query) {
        requireSuperAdmin(actor);
        StringBuilder sql = new StringBuilder("""
                SELECT i.id, i.community_id, i.code, i.name, i.institution_type, i.status, i.address AS city,
                       i.group_id, g.name AS group_name,
                       COALESCE(s.plan_code, 'FREE_PILOT') AS plan_code,
                       COALESCE(s.status, 'ACTIVE') AS subscription_status,
                       b.custom_domain,
                       (SELECT COUNT(*) FROM manacommunity.education_branches br WHERE br.institution_id = i.id) AS branch_count,
                       (SELECT COUNT(*) FROM manacommunity.education_students st WHERE st.institution_id = i.id) AS student_count,
                       i.created_at
                FROM manacommunity.education_institutions i
                LEFT JOIN manacommunity.education_groups g ON g.id = i.group_id
                LEFT JOIN manacommunity.education_institution_subscriptions s ON s.institution_id = i.id
                LEFT JOIN manacommunity.education_institution_branding b ON b.institution_id = i.id
                WHERE 1=1
                """);
        List<Object> params = new ArrayList<>();
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            sql.append(" AND UPPER(i.status) = UPPER(?)");
            params.add(status.trim());
        }
        if (query != null && !query.isBlank()) {
            sql.append(" AND (LOWER(i.name) LIKE LOWER(?) OR LOWER(i.code) LIKE LOWER(?) OR LOWER(COALESCE(i.address,'')) LIKE LOWER(?))");
            String like = "%" + query.trim() + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY i.created_at DESC, i.id DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), params.toArray());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> verifications(UserPrincipal actor, String status) {
        requireSuperAdmin(actor);
        String sql = """
                SELECT v.id, v.institution_id, v.community_id, i.name AS institution_name, i.code AS institution_code,
                       v.status, v.review_note AS notes, v.submitted_at, v.reviewed_at
                FROM manacommunity.education_verifications v
                JOIN manacommunity.education_institutions i ON i.id = v.institution_id
                """ + (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status) ? " WHERE UPPER(v.status) = UPPER(?)" : "")
                + " ORDER BY v.submitted_at DESC, v.id DESC LIMIT 200";
        return (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status))
                ? jdbc.queryForList(sql, status.trim())
                : jdbc.queryForList(sql);
    }

    @Transactional
    public Map<String, Object> reviewVerification(UserPrincipal actor, long verificationId, Map<String, Object> body) {
        requireSuperAdmin(actor);
        String decision = String.valueOf(body.getOrDefault("decision", body.getOrDefault("status", "APPROVED"))).trim().toUpperCase(Locale.ROOT);
        if (!Set.of("APPROVED", "REJECTED").contains(decision)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "decision must be APPROVED or REJECTED");
        }
        String notes = body.get("notes") == null ? null : body.get("notes").toString().trim();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                UPDATE manacommunity.education_verifications
                SET status = ?, review_note = COALESCE(?, review_note), reviewed_by = ?, reviewed_at = NOW()
                WHERE id = ?
                RETURNING id, institution_id, status, review_note AS notes, reviewed_at
                """, decision, notes, access.user(actor), verificationId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Verification request not found");
        Map<String, Object> updated = rows.get(0);
        long instId = ((Number) updated.get("institution_id")).longValue();
        String instStatus = "APPROVED".equals(decision) ? "VERIFIED" : "REJECTED";
        jdbc.update("UPDATE manacommunity.education_institutions SET status = ?, updated_at = NOW() WHERE id = ?", instStatus, instId);
        return updated;
    }

    // ================================================================ Education Groups / Chains / Trusts

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listGroups(UserPrincipal actor) {
        requireSuperAdmin(actor);
        return jdbc.queryForList("""
                SELECT g.id, g.code, g.name, g.group_type, g.headquarters_city,
                       g.contact_name, g.contact_email, g.contact_phone, g.status, g.created_at,
                       (SELECT COUNT(*) FROM manacommunity.education_institutions i WHERE i.group_id = g.id) AS institution_count,
                       (SELECT COUNT(*) FROM manacommunity.education_students s
                        JOIN manacommunity.education_institutions i ON i.id = s.institution_id
                        WHERE i.group_id = g.id) AS total_students
                FROM manacommunity.education_groups g
                ORDER BY g.name
                """);
    }

    @Transactional
    public Map<String, Object> createGroup(UserPrincipal actor, Map<String, Object> body) {
        requireSuperAdmin(actor);
        String code = String.valueOf(body.getOrDefault("code", "")).trim().toUpperCase(Locale.ROOT);
        String name = String.valueOf(body.getOrDefault("name", "")).trim();
        if (code.isEmpty() || name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "code and name are required");
        }
        String groupType = String.valueOf(body.getOrDefault("groupType", "SCHOOL_CHAIN")).trim().toUpperCase(Locale.ROOT);
        return jdbc.queryForMap("""
                INSERT INTO manacommunity.education_groups
                    (code, name, group_type, headquarters_city, contact_name, contact_email, contact_phone, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id, code, name, group_type, headquarters_city, contact_name, contact_email, contact_phone, status, created_at
                """, code, name, groupType,
                blankToNull(body.get("headquartersCity")),
                blankToNull(body.get("contactName")),
                blankToNull(body.get("contactEmail")),
                blankToNull(body.get("contactPhone")),
                access.user(actor));
    }

    @Transactional
    public Map<String, Object> attachInstitutionToGroup(UserPrincipal actor, long groupId, long institutionId) {
        requireSuperAdmin(actor);
        int updated = jdbc.update("UPDATE manacommunity.education_institutions SET group_id = ?, updated_at = NOW() WHERE id = ?", groupId, institutionId);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Institution not found");
        return Map.of("groupId", groupId, "institutionId", institutionId, "linked", true);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> groupAnalytics(UserPrincipal actor, long groupId) {
        requireSuperAdmin(actor);
        List<Map<String, Object>> grp = jdbc.queryForList("SELECT id, code, name, group_type, headquarters_city, status FROM manacommunity.education_groups WHERE id = ?", groupId);
        if (grp.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Education group not found");
        List<Map<String, Object>> schools = jdbc.queryForList("""
                SELECT i.id, i.code, i.name, i.institution_type, i.status, i.address AS city,
                       (SELECT COUNT(*) FROM manacommunity.education_branches b WHERE b.institution_id = i.id) AS branches,
                       (SELECT COUNT(*) FROM manacommunity.education_students s WHERE s.institution_id = i.id) AS students,
                       (SELECT COUNT(*) FROM manacommunity.education_institution_members m WHERE m.institution_id = i.id AND m.status = 'ACTIVE') AS staff
                FROM manacommunity.education_institutions i
                WHERE i.group_id = ?
                ORDER BY i.name
                """, groupId);
        long totalStudents = schools.stream().mapToLong(r -> ((Number) r.getOrDefault("students", 0)).longValue()).sum();
        long totalBranches = schools.stream().mapToLong(r -> ((Number) r.getOrDefault("branches", 0)).longValue()).sum();
        long totalStaff = schools.stream().mapToLong(r -> ((Number) r.getOrDefault("staff", 0)).longValue()).sum();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("group", grp.get(0));
        out.put("institutionCount", schools.size());
        out.put("totalBranches", totalBranches);
        out.put("totalStudents", totalStudents);
        out.put("totalStaff", totalStaff);
        out.put("institutions", schools);
        return out;
    }

    // ================================================================ Platform Module Marketplace Catalog

    @Transactional(readOnly = true)
    public List<Map<String, Object>> moduleCatalog(UserPrincipal actor) {
        requireSuperAdmin(actor);
        return jdbc.queryForList("""
                SELECT module_code, display_name, category, description, platform_enabled, default_tier, updated_at
                FROM manacommunity.education_platform_module_catalog
                ORDER BY category, module_code
                """);
    }

    @Transactional
    public Map<String, Object> togglePlatformModule(UserPrincipal actor, String moduleCode, Map<String, Object> body) {
        requireSuperAdmin(actor);
        String code = moduleCode.trim().toUpperCase(Locale.ROOT);
        boolean enabled = Boolean.parseBoolean(String.valueOf(body.getOrDefault("platformEnabled", true)));
        String defaultTier = blankToNull(body.get("defaultTier"));
        List<Map<String, Object>> rows = jdbc.queryForList("""
                UPDATE manacommunity.education_platform_module_catalog
                SET platform_enabled = ?,
                    default_tier = COALESCE(?, default_tier),
                    updated_by = ?,
                    updated_at = NOW()
                WHERE module_code = ?
                RETURNING module_code, display_name, category, description, platform_enabled, default_tier, updated_at
                """, enabled, defaultTier, access.user(actor), code);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown platform module: " + code);
        return rows.get(0);
    }

    // ================================================================ Subscriptions Management

    @Transactional(readOnly = true)
    public List<Map<String, Object>> subscriptions(UserPrincipal actor) {
        requireSuperAdmin(actor);
        return jdbc.queryForList("""
                SELECT s.id, s.institution_id, s.community_id, i.name AS institution_name, i.code AS institution_code,
                       s.plan_code, p.name AS plan_name, s.billing_cycle, s.status, s.price,
                       s.max_students, s.max_branches, s.starts_on, s.renews_on, s.module_overrides::text AS module_overrides
                FROM manacommunity.education_institution_subscriptions s
                JOIN manacommunity.education_institutions i ON i.id = s.institution_id
                LEFT JOIN manacommunity.education_subscription_plans p ON p.code = s.plan_code
                ORDER BY s.updated_at DESC, s.id DESC LIMIT 300
                """);
    }

    @Transactional
    public Map<String, Object> updateInstitutionSubscription(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        requireSuperAdmin(actor);
        String planCode = String.valueOf(body.getOrDefault("planCode", "STANDARD")).trim().toUpperCase(Locale.ROOT);
        String status = String.valueOf(body.getOrDefault("status", "ACTIVE")).trim().toUpperCase(Locale.ROOT);
        String cycle = String.valueOf(body.getOrDefault("billingCycle", "MONTHLY")).trim().toUpperCase(Locale.ROOT);
        List<Map<String, Object>> instRows = jdbc.queryForList("SELECT community_id FROM manacommunity.education_institutions WHERE id = ?", institutionId);
        if (instRows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Institution not found");
        long cid = ((Number) instRows.get(0).get("community_id")).longValue();

        int updated = jdbc.update("""
                UPDATE manacommunity.education_institution_subscriptions
                SET plan_code = ?, status = ?, billing_cycle = ?, updated_at = NOW()
                WHERE institution_id = ?
                """, planCode, status, cycle, institutionId);
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO manacommunity.education_institution_subscriptions
                        (institution_id, community_id, plan_code, billing_cycle, status, price, max_students, max_branches, starts_on, renews_on, created_by)
                    VALUES (?, ?, ?, ?, ?, 0, 500, 3, CURRENT_DATE, CURRENT_DATE + 30, ?)
                    """, institutionId, cid, planCode, cycle, status, access.user(actor));
        }
        return Map.of("institutionId", institutionId, "planCode", planCode, "status", status, "billingCycle", cycle);
    }

    private long count(String sql) {
        try {
            Long v = jdbc.queryForObject(sql, Long.class);
            return v == null ? 0L : v;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static String blankToNull(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
