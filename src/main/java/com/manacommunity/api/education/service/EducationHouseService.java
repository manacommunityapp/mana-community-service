package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * House system: houses, yearly membership, an append-only points ledger and the leaderboard.
 *
 * <p>Who can do what: administrators manage houses, categories and reversals and can award house-level points; a teacher
 * can award points only to students in their allocated sections, within a per-category daily cap; members, students and
 * guardians read the leaderboard, and a guardian sees only their own child's contributions.
 */
@Service
@RequiredArgsConstructor
public class EducationHouseService {
    private static final String MODULE = "HOUSES";
    private static final int MAX_POINTS = 100;
    private static final int DEFAULT_TEACHER_DAILY_CAP = 20;
    private static final List<Object[]> DEFAULT_CATEGORIES = List.of(
            new Object[]{"ACADEMIC", "Academic", 5, false}, new Object[]{"SPORTS", "Sports", 10, false},
            new Object[]{"CULTURAL", "Cultural", 5, false}, new Object[]{"ATTENDANCE", "Attendance", 2, false},
            new Object[]{"DISCIPLINE", "Discipline", -5, true}, new Object[]{"OTHER", "Other", 5, true});

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;
    private final EducationDashboardService dashboard;

    private long scope(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        return cid;
    }

    // ================================================================== houses & members

    @Transactional
    public Map<String, Object> createHouse(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.HOUSES_MANAGE);
        try {
            Long id = jdbc.queryForObject("INSERT INTO manacommunity.education_houses(institution_id,community_id,name,color,motto,created_by) VALUES (?,?,?,?,?,?) RETURNING id",
                    Long.class, institutionId, cid, requiredText(body, "name", 80), optionalText(body, "color", 7), optionalText(body, "motto", 200), access.user(actor));
            return access.one("SELECT * FROM manacommunity.education_houses WHERE id=? AND community_id=?", id, cid);
        } catch (DuplicateKeyException dup) {
            throw bad("A house with this name already exists");
        } catch (org.springframework.dao.DataIntegrityViolationException bad) {
            throw bad("color must look like #1A2B3C");
        }
    }

    @Transactional
    public Map<String, Object> updateHouse(UserPrincipal actor, long institutionId, long houseId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.HOUSES_MANAGE);
        Map<String, Object> h = access.one("SELECT * FROM manacommunity.education_houses WHERE id=? AND institution_id=? AND community_id=?", houseId, institutionId, cid);
        boolean active = body.containsKey("active") ? Boolean.TRUE.equals(body.get("active")) : Boolean.TRUE.equals(h.get("active"));
        String motto = body.containsKey("motto") ? optionalText(body, "motto", 200) : (String) h.get("motto");
        String color = body.containsKey("color") ? optionalText(body, "color", 7) : (String) h.get("color");
        try {
            jdbc.update("UPDATE manacommunity.education_houses SET active=?,motto=?,color=? WHERE id=? AND community_id=?", active, motto, color, houseId, cid);
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw bad("color must look like #1A2B3C");
        }
        return access.one("SELECT * FROM manacommunity.education_houses WHERE id=? AND community_id=?", houseId, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> houses(UserPrincipal actor, long institutionId) {
        long cid = scope(actor, institutionId);
        requireReader(actor, institutionId, cid);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_houses WHERE institution_id=? AND community_id=? ORDER BY name", institutionId, cid);
    }

    /** Assigns (or moves) students for one academic year; points already awarded stay with the house that earned them. */
    @Transactional
    public Map<String, Object> assignStudents(UserPrincipal actor, long institutionId, long houseId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.HOUSES_MANAGE);
        activeHouse(institutionId, cid, houseId);
        long year = yearOrActive(institutionId, cid, optionalLong(body, "academicYearId"));
        if (!(body.get("studentIds") instanceof List<?> ids) || ids.isEmpty()) throw bad("studentIds must list at least one student");
        if (ids.size() > 1000) throw bad("At most 1000 students can be assigned at once");
        int assigned = 0;
        for (Object raw : ids) {
            long studentId = raw instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(raw));
            access.requireStudent(institutionId, cid, studentId);
            jdbc.update("INSERT INTO manacommunity.education_house_members(institution_id,community_id,house_id,student_id,academic_year_id,assigned_by) VALUES (?,?,?,?,?,?) "
                            + "ON CONFLICT (student_id,academic_year_id) DO UPDATE SET house_id=EXCLUDED.house_id,assigned_by=EXCLUDED.assigned_by,assigned_at=NOW()",
                    institutionId, cid, houseId, studentId, year, access.user(actor));
            assigned++;
        }
        return Map.of("assigned", assigned, "academicYearId", year);
    }

    /** Spreads enrolled, not-yet-assigned students across active houses, always into the smallest house (sections interleaved). */
    @Transactional
    public Map<String, Object> autoAssign(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.HOUSES_MANAGE);
        long year = yearOrActive(institutionId, cid, optionalLong(body, "academicYearId"));
        List<Map<String, Object>> houses = jdbc.queryForList(
                "SELECT h.id, (SELECT COUNT(*) FROM manacommunity.education_house_members m WHERE m.house_id=h.id AND m.academic_year_id=?) AS members FROM manacommunity.education_houses h "
                        + "WHERE h.institution_id=? AND h.community_id=? AND h.active=TRUE ORDER BY h.id", year, institutionId, cid);
        if (houses.size() < 2) throw bad("Create at least two active houses before auto-assigning");
        long[] size = new long[houses.size()];
        for (int i = 0; i < size.length; i++) size[i] = ((Number) houses.get(i).get("members")).longValue();
        List<Long> students = jdbc.queryForList(
                "SELECT e.student_id FROM manacommunity.education_student_enrollments e WHERE e.institution_id=? AND e.community_id=? AND e.academic_year_id=? AND e.status='ACTIVE' "
                        + "AND NOT EXISTS (SELECT 1 FROM manacommunity.education_house_members m WHERE m.student_id=e.student_id AND m.academic_year_id=e.academic_year_id) "
                        + "ORDER BY e.section_id, e.student_id", Long.class, institutionId, cid, year);
        int placed = 0;
        for (Long studentId : students) {
            int pick = 0;
            for (int i = 1; i < size.length; i++) if (size[i] < size[pick]) pick = i;
            jdbc.update("INSERT INTO manacommunity.education_house_members(institution_id,community_id,house_id,student_id,academic_year_id,assigned_by) VALUES (?,?,?,?,?,?) ON CONFLICT (student_id,academic_year_id) DO NOTHING",
                    institutionId, cid, houses.get(pick).get("id"), studentId, year, access.user(actor));
            size[pick]++;
            placed++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("placed", placed);
        out.put("academicYearId", year);
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> members(UserPrincipal actor, long institutionId, Long houseId, Long academicYearId) {
        long cid = scope(actor, institutionId);
        if (!access.has(actor, institutionId, EducationPermission.HOUSES_STAFF_VIEW)) throw forbidden("Staff access is required to list house members");
        long year = yearOrActive(institutionId, cid, academicYearId);
        StringBuilder sql = new StringBuilder("SELECT m.house_id, h.name AS house_name, m.student_id, s.admission_number, s.given_name, s.family_name FROM manacommunity.education_house_members m "
                + "JOIN manacommunity.education_houses h ON h.id=m.house_id JOIN manacommunity.education_students s ON s.id=m.student_id AND s.institution_id=m.institution_id AND s.community_id=m.community_id "
                + "WHERE m.institution_id=? AND m.community_id=? AND m.academic_year_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid, year));
        if (houseId != null) {
            sql.append(" AND m.house_id=?");
            args.add(houseId);
        }
        sql.append(" ORDER BY h.name, s.admission_number LIMIT 2000");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    // ================================================================== categories

    @Transactional
    public List<Map<String, Object>> categories(UserPrincipal actor, long institutionId) {
        long cid = scope(actor, institutionId);
        requireReader(actor, institutionId, cid);
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_house_point_categories WHERE institution_id=? AND community_id=?", Integer.class, institutionId, cid);
        if ((n == null || n == 0) && access.has(actor, institutionId, EducationPermission.HOUSES_MANAGE)) {
            for (Object[] c : DEFAULT_CATEGORIES) {
                jdbc.update("INSERT INTO manacommunity.education_house_point_categories(institution_id,community_id,code,name,default_points,allow_negative) VALUES (?,?,?,?,?,?) ON CONFLICT (institution_id,code) DO NOTHING",
                        institutionId, cid, c[0], c[1], c[2], c[3]);
            }
        }
        return jdbc.queryForList("SELECT * FROM manacommunity.education_house_point_categories WHERE institution_id=? AND community_id=? AND active=TRUE ORDER BY name", institutionId, cid);
    }

    @Transactional
    public Map<String, Object> createCategory(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.HOUSES_MANAGE);
        long points = optionalLong(body, "defaultPoints") == null ? 5 : requiredLong(body, "defaultPoints");
        if (points == 0 || Math.abs(points) > MAX_POINTS) throw bad("defaultPoints must be non-zero and within " + MAX_POINTS);
        Long cap = optionalLong(body, "dailyTeacherCap");
        if (cap != null && cap <= 0) throw bad("dailyTeacherCap must be positive");
        try {
            Long id = jdbc.queryForObject("INSERT INTO manacommunity.education_house_point_categories(institution_id,community_id,code,name,default_points,allow_negative,daily_teacher_cap) VALUES (?,?,?,?,?,?,?) RETURNING id",
                    Long.class, institutionId, cid, requiredText(body, "code", 30).toUpperCase(java.util.Locale.ROOT), requiredText(body, "name", 80), (int) points,
                    Boolean.TRUE.equals(body.get("allowNegative")) || points < 0, cap == null ? null : cap.intValue());
            return access.one("SELECT * FROM manacommunity.education_house_point_categories WHERE id=? AND community_id=?", id, cid);
        } catch (DuplicateKeyException dup) {
            throw bad("A category with this code already exists");
        }
    }

    // ================================================================== points

    @Transactional
    public Map<String, Object> award(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.HOUSES_AWARD);
        boolean admin = access.has(actor, institutionId, EducationPermission.HOUSES_MANAGE);
        Map<String, Object> cat = access.one("SELECT * FROM manacommunity.education_house_point_categories WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE",
                requiredLong(body, "categoryId"), institutionId, cid);
        int points = optionalLong(body, "points") == null ? ((Number) cat.get("default_points")).intValue() : (int) requiredLong(body, "points");
        if (points == 0 || Math.abs(points) > MAX_POINTS) throw bad("points must be non-zero and at most " + MAX_POINTS + " either way");
        if (points < 0 && !Boolean.TRUE.equals(cat.get("allow_negative"))) throw bad("This category does not allow deductions");
        String reason = requiredText(body, "reason", 300);
        Long studentId = optionalLong(body, "studentId");
        long year;
        long houseId;
        if (studentId != null) {
            access.requireStudent(institutionId, cid, studentId);
            if (!admin && !access.teacherTeachesStudent(actor, institutionId, studentId)) throw forbidden("Teachers may only award points to students in their allocated sections");
            Map<String, Object> m = activeMembership(institutionId, cid, studentId);
            houseId = ((Number) m.get("house_id")).longValue();
            year = ((Number) m.get("academic_year_id")).longValue();
        } else {
            if (!admin) throw forbidden("Only an administrator can award points to a house without naming a student");
            houseId = requiredLong(body, "houseId");
            activeHouse(institutionId, cid, houseId);
            year = yearOrActive(institutionId, cid, optionalLong(body, "academicYearId"));
        }
        if (!admin && points > 0) enforceTeacherCap(institutionId, cid, access.user(actor), cat, points);
        Long id = insertPoints(institutionId, cid, houseId, studentId, year, ((Number) cat.get("id")).longValue(), points, reason, "MANUAL", null, null, access.user(actor));
        if (studentId != null) notifyStudent(institutionId, cid, studentId, points, reason, id);
        return access.one("SELECT * FROM manacommunity.education_house_points WHERE id=? AND community_id=?", id, cid);
    }

    /**
     * Hook for automated sources (sports results, exams, attendance streaks, discipline). Idempotent per
     * (source type, source id, student): a repeat call returns the existing entry instead of awarding again.
     */
    @Transactional
    public Map<String, Object> awardFromSource(long institutionId, long cid, long studentId, String categoryCode, int points, String reason, String sourceType, long sourceId, long actingUserId) {
        if (!Set.of("SPORTS", "EVENT", "EXAM", "ATTENDANCE", "DISCIPLINE").contains(sourceType)) throw bad("Unsupported point source");
        if (points == 0 || Math.abs(points) > MAX_POINTS) throw bad("points must be non-zero and at most " + MAX_POINTS + " either way");
        List<Map<String, Object>> existing = jdbc.queryForList("SELECT * FROM manacommunity.education_house_points WHERE institution_id=? AND source_type=? AND source_id=? AND student_id=?",
                institutionId, sourceType, sourceId, studentId);
        if (!existing.isEmpty()) return existing.get(0);
        Map<String, Object> cat = access.one("SELECT * FROM manacommunity.education_house_point_categories WHERE institution_id=? AND community_id=? AND code=? AND active=TRUE", institutionId, cid, categoryCode);
        Map<String, Object> m = activeMembership(institutionId, cid, studentId);
        Long id = insertPoints(institutionId, cid, ((Number) m.get("house_id")).longValue(), studentId, ((Number) m.get("academic_year_id")).longValue(),
                ((Number) cat.get("id")).longValue(), points, reason, sourceType, sourceId, null, actingUserId);
        notifyStudent(institutionId, cid, studentId, points, reason, id);
        return access.one("SELECT * FROM manacommunity.education_house_points WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional
    public Map<String, Object> reverse(UserPrincipal actor, long institutionId, long pointId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.HOUSES_MANAGE);
        Map<String, Object> p = access.one("SELECT * FROM manacommunity.education_house_points WHERE id=? AND institution_id=? AND community_id=?", pointId, institutionId, cid);
        if ("REVERSAL".equals(p.get("source_type"))) throw bad("A reversal cannot itself be reversed");
        String reason = "Reversal: " + requiredText(body, "reason", 280);
        try {
            Long id = insertPoints(institutionId, cid, ((Number) p.get("house_id")).longValue(), p.get("student_id") == null ? null : ((Number) p.get("student_id")).longValue(),
                    ((Number) p.get("academic_year_id")).longValue(), ((Number) p.get("category_id")).longValue(), -((Number) p.get("points")).intValue(), reason, "REVERSAL", null, pointId, access.user(actor));
            return access.one("SELECT * FROM manacommunity.education_house_points WHERE id=? AND community_id=?", id, cid);
        } catch (DuplicateKeyException dup) {
            throw bad("This entry has already been reversed");
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> ledger(UserPrincipal actor, long institutionId, Long houseId, Long studentId) {
        long cid = scope(actor, institutionId);
        StringBuilder sql = new StringBuilder("SELECT p.*, c.name AS category_name, h.name AS house_name, s.admission_number, s.given_name, s.family_name FROM manacommunity.education_house_points p "
                + "JOIN manacommunity.education_house_point_categories c ON c.id=p.category_id JOIN manacommunity.education_houses h ON h.id=p.house_id "
                + "LEFT JOIN manacommunity.education_students s ON s.id=p.student_id AND s.institution_id=p.institution_id AND s.community_id=p.community_id WHERE p.institution_id=? AND p.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (!access.has(actor, institutionId, EducationPermission.HOUSES_STAFF_VIEW)) {
            sql.append(" AND p.student_id IS NOT NULL AND EXISTS (SELECT 1 FROM manacommunity.education_student_guardians g WHERE g.student_id=p.student_id AND g.institution_id=p.institution_id AND g.community_id=p.community_id AND g.guardian_user_id=? AND g.status='ACTIVE' AND g.portal_access=TRUE)");
            args.add(access.user(actor));
        }
        if (houseId != null) {
            sql.append(" AND p.house_id=?");
            args.add(houseId);
        }
        if (studentId != null) {
            sql.append(" AND p.student_id=?");
            args.add(studentId);
        }
        sql.append(" ORDER BY p.awarded_at DESC, p.id DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** Leaderboard for a year and optional date range: total, category split and member count per house, highest first. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> leaderboard(UserPrincipal actor, long institutionId, Long academicYearId, LocalDate from, LocalDate to) {
        long cid = scope(actor, institutionId);
        requireReader(actor, institutionId, cid);
        long year = yearOrActive(institutionId, cid, academicYearId);
        StringBuilder range = new StringBuilder();
        if (from != null) range.append(" AND p.awarded_at >= ?");
        if (to != null) range.append(" AND p.awarded_at < ?");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT h.id AS house_id, h.name, h.color, COALESCE(SUM(p.points),0) AS total_points, "
                        + "(SELECT COUNT(*) FROM manacommunity.education_house_members m WHERE m.house_id=h.id AND m.academic_year_id=?) AS members "
                        + "FROM manacommunity.education_houses h LEFT JOIN manacommunity.education_house_points p ON p.house_id=h.id AND p.academic_year_id=" + year + range
                        + " WHERE h.institution_id=? AND h.community_id=? AND h.active=TRUE GROUP BY h.id, h.name, h.color ORDER BY total_points DESC, h.name",
                leaderboardArgs(year, institutionId, cid, from, to));
        int rank = 0;
        long prevTotal = Long.MIN_VALUE;
        int position = 0;
        for (Map<String, Object> r : rows) {
            position++;
            long total = ((Number) r.get("total_points")).longValue();
            if (total != prevTotal) rank = position;
            prevTotal = total;
            r.put("rank", rank);
            r.put("by_category", jdbc.queryForList(
                    "SELECT c.name AS category, SUM(p.points) AS points FROM manacommunity.education_house_points p JOIN manacommunity.education_house_point_categories c ON c.id=p.category_id "
                            + "WHERE p.house_id=? AND p.academic_year_id=? GROUP BY c.name ORDER BY points DESC", r.get("house_id"), year));
        }
        return rows;
    }

    /** A student's own contribution, for staff and the student's guardians. */
    @Transactional(readOnly = true)
    public Map<String, Object> studentContribution(UserPrincipal actor, long institutionId, long studentId) {
        long cid = scope(actor, institutionId);
        if (!access.has(actor, institutionId, EducationPermission.HOUSES_STAFF_VIEW) && !access.isGuardianOf(actor, institutionId, studentId)) throw forbidden("Staff or guardian access is required");
        access.requireStudent(institutionId, cid, studentId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("studentId", studentId);
        List<Map<String, Object>> house = jdbc.queryForList("SELECT h.id, h.name, h.color FROM manacommunity.education_house_members m JOIN manacommunity.education_houses h ON h.id=m.house_id "
                + "JOIN manacommunity.education_academic_years y ON y.id=m.academic_year_id WHERE m.student_id=? AND m.institution_id=? AND m.community_id=? AND y.status='ACTIVE'", studentId, institutionId, cid);
        out.put("house", house.isEmpty() ? null : house.get(0));
        out.put("points", jdbc.queryForObject("SELECT COALESCE(SUM(points),0) FROM manacommunity.education_house_points WHERE institution_id=? AND community_id=? AND student_id=?", Long.class, institutionId, cid, studentId));
        return out;
    }

    // ------------------------------------------------------------------ helpers

    private static Object[] leaderboardArgs(long year, long institutionId, long cid, LocalDate from, LocalDate to) {
        // SQL placeholder order: members-year, [range from], [range to], institution, community
        List<Object> ordered = new ArrayList<>();
        ordered.add(year);
        if (from != null) ordered.add(java.sql.Timestamp.valueOf(from.atStartOfDay()));
        if (to != null) ordered.add(java.sql.Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
        ordered.add(institutionId);
        ordered.add(cid);
        return ordered.toArray();
    }

    private Long insertPoints(long institutionId, long cid, long houseId, Long studentId, long year, long categoryId, int points, String reason, String sourceType, Long sourceId, Long reverses, long by) {
        return jdbc.queryForObject(
                "INSERT INTO manacommunity.education_house_points(institution_id,community_id,house_id,student_id,academic_year_id,category_id,points,reason,source_type,source_id,reverses_id,awarded_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, houseId, studentId, year, categoryId, points, reason, sourceType, sourceId, reverses, by);
    }

    private void enforceTeacherCap(long institutionId, long cid, long teacherId, Map<String, Object> cat, int points) {
        int cap = cat.get("daily_teacher_cap") == null ? DEFAULT_TEACHER_DAILY_CAP : ((Number) cat.get("daily_teacher_cap")).intValue();
        Long given = jdbc.queryForObject("SELECT COALESCE(SUM(points),0) FROM manacommunity.education_house_points WHERE institution_id=? AND community_id=? AND awarded_by=? AND category_id=? "
                + "AND source_type='MANUAL' AND points>0 AND awarded_at >= CURRENT_DATE", Long.class, institutionId, cid, teacherId, cat.get("id"));
        if ((given == null ? 0 : given) + points > cap) throw bad("Daily limit of " + cap + " points for this category would be exceeded");
    }

    private Map<String, Object> activeMembership(long institutionId, long cid, long studentId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT m.house_id, m.academic_year_id FROM manacommunity.education_house_members m JOIN manacommunity.education_academic_years y ON y.id=m.academic_year_id "
                + "JOIN manacommunity.education_houses h ON h.id=m.house_id WHERE m.student_id=? AND m.institution_id=? AND m.community_id=? AND y.status='ACTIVE' AND h.active=TRUE", studentId, institutionId, cid);
        if (rows.isEmpty()) throw bad("This student is not in a house for the active academic year");
        return rows.get(0);
    }

    private void activeHouse(long institutionId, long cid, long houseId) {
        access.one("SELECT id FROM manacommunity.education_houses WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE", houseId, institutionId, cid);
    }

    private long yearOrActive(long institutionId, long cid, Long requested) {
        if (requested != null) {
            access.one("SELECT id FROM manacommunity.education_academic_years WHERE id=? AND institution_id=? AND community_id=?", requested, institutionId, cid);
            return requested;
        }
        List<Long> active = jdbc.queryForList("SELECT id FROM manacommunity.education_academic_years WHERE institution_id=? AND community_id=? AND status='ACTIVE'", Long.class, institutionId, cid);
        if (active.isEmpty()) throw bad("There is no active academic year; pass academicYearId");
        return active.get(0);
    }

    /** Members, guardians and linked student accounts may read the leaderboard. */
    private void requireReader(UserPrincipal actor, long institutionId, long cid) {
        if (access.superAdmin(actor) || access.roleOrNull(actor, institutionId) != null || access.hasGuardianLink(institutionId, cid, access.user(actor))) return;
        Integer student = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_student_accounts WHERE institution_id=? AND community_id=? AND user_id=?", Integer.class, institutionId, cid, access.user(actor));
        if (student == null || student == 0) throw forbidden("Institution membership, guardian or student access is required");
    }

    private void notifyStudent(long institutionId, long cid, long studentId, int points, String reason, Long pointId) {
        dashboard.notifyParents(institutionId, cid, studentId, "HOUSE_POINTS", points > 0 ? "House points earned" : "House points deducted",
                truncate((points > 0 ? "+" : "") + points + " house points: " + reason, 400), "HOUSE_POINTS", pointId);
    }

}
