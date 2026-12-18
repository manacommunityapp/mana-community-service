package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Health room: nurse visits / injuries and periodic check-ups. Medical data is sensitive, so only administrators and
 * STAFF (the nurse) can read or write across students; guardians see their own child's records only.
 */
@Service
@RequiredArgsConstructor
public class EducationHealthService {
    private static final String MODULE = "HEALTH";
    private static final Set<String> OUTCOMES = Set.of("RETURNED_TO_CLASS", "RESTED", "PARENT_NOTIFIED", "SENT_HOME", "REFERRED");
    private static final Set<String> CHECKUPS = Set.of("ANNUAL", "DENTAL", "VISION", "HEARING", "VACCINATION", "OTHER");

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;
    private final EducationDashboardService dashboard;

    @Transactional
    public Map<String, Object> recordVisit(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.HEALTH_WRITE);
        long studentId = requiredLong(body, "studentId");
        access.requireStudent(institutionId, cid, studentId);
        String outcome = upper(body, "outcome", "RETURNED_TO_CLASS");
        if (!OUTCOMES.contains(outcome)) throw bad("Invalid outcome");
        Timestamp when = body.get("visitAt") == null || body.get("visitAt").toString().isBlank() ? new Timestamp(System.currentTimeMillis()) : timestamp(body.get("visitAt"));
        if (when.after(new Timestamp(System.currentTimeMillis() + 5 * 60_000L))) throw bad("visitAt cannot be in the future");
        boolean injury = Boolean.TRUE.equals(body.get("isInjury"));
        boolean notify = Boolean.TRUE.equals(body.get("parentNotified")) || Set.of("PARENT_NOTIFIED", "SENT_HOME", "REFERRED").contains(outcome) || injury;
        String reason = requiredText(body, "reason", 300);
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_nurse_visits(institution_id,community_id,student_id,visit_at,reason,is_injury,treatment,outcome,parent_notified,attended_by) VALUES (?,?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, studentId, when, reason, injury, optionalText(body, "treatment", 600), outcome, notify, access.user(actor));
        if (notify) {
            String text = (injury ? "Injury reported: " : "Health room visit: ") + reason + " (" + outcome.toLowerCase().replace('_', ' ') + ")";
            dashboard.notifyParents(institutionId, cid, studentId, injury ? "NURSE_INJURY" : "NURSE_VISIT", injury ? "Injury at school" : "Health room visit", truncate(text, 400), "NURSE_VISIT", id);
        }
        return access.one("SELECT * FROM manacommunity.education_nurse_visits WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> visits(UserPrincipal actor, long institutionId, Long studentId, Boolean injuriesOnly) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        StringBuilder sql = new StringBuilder("SELECT v.*, s.given_name, s.family_name, s.admission_number FROM manacommunity.education_nurse_visits v "
                + "JOIN manacommunity.education_students s ON s.id=v.student_id AND s.institution_id=v.institution_id AND s.community_id=v.community_id WHERE v.institution_id=? AND v.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        restrictToChildren(actor, institutionId, "v", sql, args);
        if (studentId != null) {
            sql.append(" AND v.student_id=?");
            args.add(studentId);
        }
        if (Boolean.TRUE.equals(injuriesOnly)) sql.append(" AND v.is_injury=TRUE");
        sql.append(" ORDER BY v.visit_at DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    @Transactional
    public Map<String, Object> recordCheckup(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.HEALTH_WRITE);
        long studentId = requiredLong(body, "studentId");
        access.requireStudent(institutionId, cid, studentId);
        String type = upper(body, "checkupType", "ANNUAL");
        if (!CHECKUPS.contains(type)) throw bad("Invalid checkupType");
        LocalDate date = requiredDate(body, "checkupDate");
        if (date.isAfter(LocalDate.now())) throw bad("checkupDate cannot be in the future");
        LocalDate next = optionalDate(body, "nextDueDate");
        if (next != null && !next.isAfter(date)) throw bad("nextDueDate must be after checkupDate");
        BigDecimal height = optionalDecimal(body, "heightCm");
        BigDecimal weight = optionalDecimal(body, "weightKg");
        if ((height != null && (height.signum() <= 0 || height.compareTo(new BigDecimal("250")) > 0)) || (weight != null && (weight.signum() <= 0 || weight.compareTo(new BigDecimal("250")) > 0))) {
            throw bad("heightCm and weightKg must be realistic positive values");
        }
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_health_checkups(institution_id,community_id,student_id,checkup_date,checkup_type,height_cm,weight_kg,findings,next_due_date,recorded_by) VALUES (?,?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, studentId, Date.valueOf(date), type, height, weight, optionalText(body, "findings", 600), next == null ? null : Date.valueOf(next), access.user(actor));
        return access.one("SELECT * FROM manacommunity.education_health_checkups WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> checkups(UserPrincipal actor, long institutionId, Long studentId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        StringBuilder sql = new StringBuilder("SELECT c.*, s.given_name, s.family_name, s.admission_number FROM manacommunity.education_health_checkups c "
                + "JOIN manacommunity.education_students s ON s.id=c.student_id AND s.institution_id=c.institution_id AND s.community_id=c.community_id WHERE c.institution_id=? AND c.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        restrictToChildren(actor, institutionId, "c", sql, args);
        if (studentId != null) {
            sql.append(" AND c.student_id=?");
            args.add(studentId);
        }
        sql.append(" ORDER BY c.checkup_date DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** Students whose most recent check-up (per type) is due within the window or overdue. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> checkupsDue(UserPrincipal actor, long institutionId, int withinDays) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.HEALTH_READ_ALL);
        int days = Math.max(0, Math.min(365, withinDays));
        return jdbc.queryForList(
                "SELECT * FROM (SELECT DISTINCT ON (c.student_id, c.checkup_type) c.student_id, s.admission_number, s.given_name, s.family_name, c.checkup_type, c.next_due_date, (c.next_due_date - CURRENT_DATE) AS days_left "
                        + "FROM manacommunity.education_health_checkups c JOIN manacommunity.education_students s ON s.id=c.student_id AND s.institution_id=c.institution_id AND s.community_id=c.community_id "
                        + "WHERE c.institution_id=? AND c.community_id=? ORDER BY c.student_id, c.checkup_type, c.checkup_date DESC, c.id DESC) latest "
                        + "WHERE next_due_date IS NOT NULL AND next_due_date <= CURRENT_DATE + ? ORDER BY next_due_date LIMIT 300",
                institutionId, cid, days);
    }

    /** Staff/admin see every row; anyone else is limited to students they are an active guardian of. */
    private void restrictToChildren(UserPrincipal actor, long institutionId, String alias, StringBuilder sql, List<Object> args) {
        if (access.has(actor, institutionId, EducationPermission.HEALTH_READ_ALL)) return;
        sql.append(" AND EXISTS (SELECT 1 FROM manacommunity.education_student_guardians g WHERE g.student_id=").append(alias).append(".student_id AND g.institution_id=").append(alias)
                .append(".institution_id AND g.community_id=").append(alias).append(".community_id AND g.guardian_user_id=? AND g.status='ACTIVE' AND g.portal_access=TRUE)");
        args.add(access.user(actor));
    }

    private static Timestamp timestamp(Object raw) {
        try {
            return Timestamp.from(OffsetDateTime.parse(raw.toString().trim()).toInstant());
        } catch (Exception e) {
            throw bad("visitAt must be an ISO-8601 timestamp with offset");
        }
    }
}
