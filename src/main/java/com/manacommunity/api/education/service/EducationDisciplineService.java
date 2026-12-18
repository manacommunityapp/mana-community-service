package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Discipline & behaviour register.
 * <ul>
 *   <li>Teachers (and administrators) can report incidents for students they teach.</li>
 *   <li>Only administrators can raise severity to CRITICAL, close/act on an incident, expose it to parents or issue a suspension.</li>
 *   <li>Guardians only ever see incidents flagged {@code parent_visible} for their own students.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class EducationDisciplineService {
    private static final Set<String> SEVERITIES = Set.of("MINOR", "MAJOR", "CRITICAL");
    private static final Set<String> STATUSES = Set.of("OPEN", "UNDER_REVIEW", "ACTION_TAKEN", "CLOSED");
    private static final Set<String> FOLLOWUP_TYPES = Set.of("COUNSELLING", "PARENT_MEETING", "WARNING", "DETENTION", "SUSPENSION", "OTHER");
    private static final String MODULE = "DISCIPLINE";

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;
    private final EducationDashboardService dashboard;

    @Transactional
    public Map<String, Object> createIncident(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        long uid = access.user(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.DISCIPLINE_REPORT);
        long studentId = requiredLong(body, "studentId");
        access.requireStudent(institutionId, cid, studentId);
        boolean admin = access.has(actor, institutionId, EducationPermission.DISCIPLINE_MANAGE);
        if (!admin && !access.teacherTeachesStudent(actor, institutionId, studentId)) {
            throw forbidden("Teachers may only report incidents for students in their allocated sections");
        }
        String severity = upper(body, "severity", "MINOR");
        if (!SEVERITIES.contains(severity)) throw bad("severity must be MINOR, MAJOR or CRITICAL");
        if ("CRITICAL".equals(severity) && !admin) throw forbidden("Only an administrator or principal can record a CRITICAL incident");
        boolean parentVisible = Boolean.TRUE.equals(body.get("parentVisible"));
        if (parentVisible && !admin) throw forbidden("Only an administrator or principal can share an incident with parents");
        String title = requiredText(body, "title", 180);
        String description = requiredText(body, "description", 2000);
        LocalDate date = body.get("incidentDate") == null || body.get("incidentDate").toString().isBlank()
                ? LocalDate.now() : parseDate(body.get("incidentDate"), "incidentDate");
        if (date.isAfter(LocalDate.now())) throw bad("incidentDate cannot be in the future");
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_discipline_incidents(institution_id,community_id,student_id,reported_by,incident_date,category,severity,title,description,action_taken,parent_visible) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, studentId, uid, Date.valueOf(date),
                upper(body, "category", "GENERAL"), severity,
                title, description, optionalText(body, "actionTaken", 1000), parentVisible);
        if ("CRITICAL".equals(severity)) {
            for (Long adminId : access.administratorIds(institutionId, cid)) {
                if (adminId != uid) {
                    access.notifyUser(institutionId, cid, adminId, "DISCIPLINE_CRITICAL",
                            "Critical discipline incident reported", title, "DISCIPLINE_INCIDENT", id);
                }
            }
        }
        if (parentVisible) notifyGuardians(institutionId, cid, studentId, id, title);
        return incident(id, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listIncidents(UserPrincipal actor, long institutionId, Long studentId, String status, String severity) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        StringBuilder sql = new StringBuilder(
                "SELECT i.*, s.given_name, s.family_name, s.admission_number FROM manacommunity.education_discipline_incidents i "
                        + "JOIN manacommunity.education_students s ON s.id=i.student_id AND s.institution_id=i.institution_id AND s.community_id=i.community_id "
                        + "WHERE i.institution_id=? AND i.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        boolean admin = access.has(actor, institutionId, EducationPermission.DISCIPLINE_MANAGE);
        boolean reporter = !admin && access.has(actor, institutionId, EducationPermission.DISCIPLINE_REPORT);
        if (reporter && !access.has(actor, institutionId, EducationPermission.ACADEMIC_VIEW_ALL)) {
            // Reporters see what they reported plus students in sections they teach or are class teacher of.
            sql.append(" AND (i.reported_by=? OR EXISTS (SELECT 1 FROM manacommunity.education_student_enrollments e "
                    + "JOIN manacommunity.education_teacher_allocations a ON a.section_id=e.section_id AND a.academic_year_id=e.academic_year_id "
                    + "AND a.institution_id=e.institution_id AND a.community_id=e.community_id "
                    + "WHERE e.student_id=i.student_id AND e.institution_id=i.institution_id AND e.community_id=i.community_id "
                    + "AND e.status='ACTIVE' AND a.teacher_user_id=? AND a.active=TRUE) OR EXISTS (SELECT 1 FROM manacommunity.education_student_enrollments e2 "
                    + "JOIN manacommunity.education_sections sc ON sc.id=e2.section_id AND sc.institution_id=e2.institution_id AND sc.community_id=e2.community_id "
                    + "WHERE e2.student_id=i.student_id AND e2.institution_id=i.institution_id AND e2.community_id=i.community_id AND e2.status='ACTIVE' AND sc.class_teacher_user_id=?))");
            args.add(access.user(actor));
            args.add(access.user(actor));
            args.add(access.user(actor));
        } else if (!admin && !reporter) {
            // Guardians: only parent-visible incidents of students they are linked to.
            sql.append(" AND i.parent_visible=TRUE AND EXISTS (SELECT 1 FROM manacommunity.education_student_guardians g "
                    + "WHERE g.student_id=i.student_id AND g.institution_id=i.institution_id AND g.community_id=i.community_id "
                    + "AND g.guardian_user_id=? AND g.status='ACTIVE' AND g.portal_access=TRUE)");
            args.add(access.user(actor));
        }
        if (studentId != null) {
            sql.append(" AND i.student_id=?");
            args.add(studentId);
        }
        if (status != null && !status.isBlank()) {
            String st = status.toUpperCase(Locale.ROOT);
            if (!STATUSES.contains(st)) throw bad("Invalid status filter");
            sql.append(" AND i.status=?");
            args.add(st);
        }
        if (severity != null && !severity.isBlank()) {
            String sv = severity.toUpperCase(Locale.ROOT);
            if (!SEVERITIES.contains(sv)) throw bad("Invalid severity filter");
            sql.append(" AND i.severity=?");
            args.add(sv);
        }
        sql.append(" ORDER BY i.incident_date DESC, i.id DESC LIMIT 300");
        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
        if (!admin && !reporter) {
            // Guardians see only what an administrator chose to share; never who reported it.
            rows.forEach(r -> r.remove("reported_by"));
        }
        return rows;
    }

    @Transactional
    public Map<String, Object> updateIncident(UserPrincipal actor, long institutionId, long incidentId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.DISCIPLINE_MANAGE);
        Map<String, Object> current = access.one(
                "SELECT * FROM manacommunity.education_discipline_incidents WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",
                incidentId, institutionId, cid);
        String status = body.get("status") == null ? String.valueOf(current.get("status")) : upper(body, "status", "OPEN");
        if (!STATUSES.contains(status)) throw bad("Invalid status");
        String severity = body.get("severity") == null ? String.valueOf(current.get("severity")) : upper(body, "severity", "MINOR");
        if (!SEVERITIES.contains(severity)) throw bad("Invalid severity");
        boolean wasVisible = Boolean.TRUE.equals(current.get("parent_visible"));
        boolean visible = body.containsKey("parentVisible") ? Boolean.TRUE.equals(body.get("parentVisible")) : wasVisible;
        String actionTaken = body.containsKey("actionTaken") ? optionalText(body, "actionTaken", 1000) : (String) current.get("action_taken");
        if (("ACTION_TAKEN".equals(status) || "CLOSED".equals(status)) && (actionTaken == null || actionTaken.isBlank())) {
            throw bad("actionTaken is required before an incident is marked ACTION_TAKEN or CLOSED");
        }
        jdbc.update(
                "UPDATE manacommunity.education_discipline_incidents SET status=?,severity=?,parent_visible=?,action_taken=?,"
                        + "closed_at=CASE WHEN ?='CLOSED' THEN COALESCE(closed_at,NOW()) ELSE NULL END,updated_at=NOW() "
                        + "WHERE id=? AND institution_id=? AND community_id=?",
                status, severity, visible, actionTaken, status, incidentId, institutionId, cid);
        if (visible && !wasVisible) {
            notifyGuardians(institutionId, cid, ((Number) current.get("student_id")).longValue(), incidentId, String.valueOf(current.get("title")));
        }
        return incident(incidentId, cid);
    }

    @Transactional
    public Map<String, Object> addFollowup(UserPrincipal actor, long institutionId, long incidentId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.DISCIPLINE_REPORT);
        Map<String, Object> inc = access.one(
                "SELECT * FROM manacommunity.education_discipline_incidents WHERE id=? AND institution_id=? AND community_id=?",
                incidentId, institutionId, cid);
        boolean admin = access.has(actor, institutionId, EducationPermission.DISCIPLINE_MANAGE);
        if (!admin && !access.teacherTeachesStudent(actor, institutionId, ((Number) inc.get("student_id")).longValue())) {
            throw forbidden("Teachers may only add follow-ups for students in their allocated sections");
        }
        String type = upper(body, "followupType", "OTHER");
        if (!FOLLOWUP_TYPES.contains(type)) throw bad("Invalid followupType");
        if (("SUSPENSION".equals(type) || "DETENTION".equals(type)) && !admin) {
            throw forbidden("Only an administrator or principal can issue a suspension or detention");
        }
        Date due = body.get("dueDate") == null || body.get("dueDate").toString().isBlank() ? null
                : Date.valueOf(parseDate(body.get("dueDate"), "dueDate"));
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_discipline_followups(institution_id,community_id,incident_id,followup_type,due_date,notes,created_by) VALUES (?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, incidentId, type, due, optionalText(body, "notes", 1000), access.user(actor));
        if (Boolean.TRUE.equals(inc.get("parent_visible")) && Set.of("PARENT_MEETING", "SUSPENSION", "WARNING", "DETENTION").contains(type)) {
            notifyGuardians(institutionId, cid, ((Number) inc.get("student_id")).longValue(), incidentId,
                    "Follow-up (" + type.toLowerCase(Locale.ROOT).replace('_', ' ') + "): " + inc.get("title"));
        }
        return access.one("SELECT * FROM manacommunity.education_discipline_followups WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> followups(UserPrincipal actor, long institutionId, long incidentId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.DISCIPLINE_REPORT);
        return jdbc.queryForList(
                "SELECT * FROM manacommunity.education_discipline_followups WHERE institution_id=? AND community_id=? AND incident_id=? ORDER BY created_at DESC",
                institutionId, cid, incidentId);
    }

    @Transactional
    public Map<String, Object> completeFollowup(UserPrincipal actor, long institutionId, long followupId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.DISCIPLINE_MANAGE);
        int n = jdbc.update(
                "UPDATE manacommunity.education_discipline_followups SET completed_at=COALESCE(completed_at,NOW()) WHERE id=? AND institution_id=? AND community_id=?",
                followupId, institutionId, cid);
        if (n == 0) throw notFound("Follow-up not found");
        return access.one("SELECT * FROM manacommunity.education_discipline_followups WHERE id=? AND community_id=?", followupId, cid);
    }

    /** Per-student behaviour summary: counts by severity/status plus the latest incidents (staff only). */
    @Transactional(readOnly = true)
    public Map<String, Object> studentSummary(UserPrincipal actor, long institutionId, long studentId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.DISCIPLINE_REPORT);
        if (!access.has(actor, institutionId, EducationPermission.DISCIPLINE_MANAGE) && !access.teacherTeachesStudent(actor, institutionId, studentId)) {
            throw forbidden("Teachers may only view students in their allocated sections");
        }
        access.requireStudent(institutionId, cid, studentId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("studentId", studentId);
        out.put("bySeverity", jdbc.queryForList(
                "SELECT severity, COUNT(*) AS total FROM manacommunity.education_discipline_incidents WHERE institution_id=? AND community_id=? AND student_id=? GROUP BY severity",
                institutionId, cid, studentId));
        out.put("openIncidents", jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_discipline_incidents WHERE institution_id=? AND community_id=? AND student_id=? AND status<>'CLOSED'",
                Long.class, institutionId, cid, studentId));
        out.put("pendingFollowups", jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_discipline_followups f JOIN manacommunity.education_discipline_incidents i ON i.id=f.incident_id "
                        + "WHERE i.institution_id=? AND i.community_id=? AND i.student_id=? AND f.completed_at IS NULL",
                Long.class, institutionId, cid, studentId));
        out.put("recent", jdbc.queryForList(
                "SELECT id,incident_date,category,severity,title,status FROM manacommunity.education_discipline_incidents WHERE institution_id=? AND community_id=? AND student_id=? ORDER BY incident_date DESC,id DESC LIMIT 10",
                institutionId, cid, studentId));
        return out;
    }

    private Map<String, Object> incident(long id, long cid) {
        return access.one("SELECT * FROM manacommunity.education_discipline_incidents WHERE id=? AND community_id=?", id, cid);
    }

    private void notifyGuardians(long institutionId, long cid, long studentId, long incidentId, String title) {
        dashboard.notifyParents(institutionId, cid, studentId, "DISCIPLINE_NOTICE", "Discipline update for your child",
                truncate(title, 400), "DISCIPLINE_INCIDENT", incidentId);
    }

    private static String upper(Map<String, Object> body, String key, String fallback) {
        Object v = body == null ? null : body.get(key);
        return v == null || v.toString().isBlank() ? fallback : v.toString().trim().toUpperCase(Locale.ROOT);
    }

    private static LocalDate parseDate(Object raw, String key) {
        try {
            return LocalDate.parse(raw.toString().trim());
        } catch (Exception e) {
            throw bad(key + " must be YYYY-MM-DD");
        }
    }
}
