package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Attendance correction workflow: a teacher requests a change to an existing class attendance record, an
 * administrator/principal approves or rejects it, and approval applies the change and writes the existing
 * {@code education_attendance_audit} row. The direct admin edit path in {@link EducationAcademicOperationsService}
 * is unchanged.
 */
@Service
@RequiredArgsConstructor
public class EducationAttendanceCorrectionService {
    private static final String MODULE = "ATTENDANCE_APPROVALS";
    private static final Set<String> STATUSES = Set.of("PRESENT", "ABSENT", "LATE", "EXCUSED");
    private static final Set<String> REQUEST_STATES = Set.of("PENDING", "APPROVED", "REJECTED", "CANCELLED");

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;

    @Transactional
    public Map<String, Object> request(UserPrincipal actor, long institutionId, long entryId, Map<String, Object> body) {
        long cid = access.community(actor);
        long uid = access.user(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.ATTENDANCE_REQUEST_CORRECTION);
        Map<String, Object> entry = access.one(
                "SELECT * FROM manacommunity.education_timetable_entries WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE", entryId, institutionId, cid);
        if (!access.has(actor, institutionId, EducationPermission.ACADEMIC_VIEW_ALL)) {
            Integer allocated = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM manacommunity.education_teacher_allocations WHERE institution_id=? AND community_id=? AND section_id=? AND academic_year_id=? AND course_id=? AND teacher_user_id=? AND active=TRUE",
                    Integer.class, institutionId, cid, entry.get("section_id"), entry.get("academic_year_id"), entry.get("course_id"), uid);
            if (allocated == null || allocated == 0) throw forbidden("Teacher is not assigned to this section and course");
        }
        long studentId = requiredLong(body, "studentId");
        LocalDate date = parseDate(body.get("attendanceDate"), "attendanceDate");
        if (date.isAfter(LocalDate.now())) throw bad("attendanceDate cannot be in the future");
        String requested = requiredText(body, "requestedStatus", 16).toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(requested)) throw bad("requestedStatus must be PRESENT, ABSENT, LATE or EXCUSED");
        String reason = requiredText(body, "reason", 500);
        if (reason.length() < 5) throw bad("Please give a meaningful reason for the correction");
        List<Map<String, Object>> record = jdbc.queryForList(
                "SELECT id, status FROM manacommunity.education_attendance_records WHERE institution_id=? AND community_id=? AND student_id=? AND attendance_date=? AND timetable_entry_id=?",
                institutionId, cid, studentId, Date.valueOf(date), entryId);
        if (record.isEmpty()) throw bad("No attendance has been recorded for this student, date and period; record it directly instead");
        String current = String.valueOf(record.get(0).get("status"));
        if (current.equals(requested)) throw bad("The record is already marked " + current);
        Long id;
        try {
            id = jdbc.queryForObject(
                    "INSERT INTO manacommunity.education_attendance_correction_requests(institution_id,community_id,attendance_record_id,student_id,timetable_entry_id,attendance_date,current_status,requested_status,reason,requested_by) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?) RETURNING id",
                    Long.class, institutionId, cid, ((Number) record.get(0).get("id")).longValue(), studentId, entryId, Date.valueOf(date), current, requested, reason, uid);
        } catch (DuplicateKeyException dup) {
            throw bad("A correction request for this attendance record is already pending");
        }
        for (Long adminId : access.administratorIds(institutionId, cid)) {
            if (adminId != uid) {
                access.notifyUser(institutionId, cid, adminId, "ATTENDANCE_CORRECTION_REQUESTED", "Attendance correction awaiting approval",
                        "Change " + current + " to " + requested + " on " + date + ": " + truncate(reason, 200), "ATTENDANCE_CORRECTION", id);
            }
        }
        return one(id, cid);
    }

    /** Administrators see all requests; teachers see the ones they raised. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UserPrincipal actor, long institutionId, String status) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        if (!access.has(actor, institutionId, EducationPermission.ATTENDANCE_REQUEST_CORRECTION) && !access.has(actor, institutionId, EducationPermission.ATTENDANCE_APPROVE)) throw EducationAccessSupport.forbidden("Attendance correction access is required");
        StringBuilder sql = new StringBuilder(
                "SELECT r.*, s.given_name, s.family_name, s.admission_number, ru.email AS requested_by_email, du.email AS decided_by_email "
                        + "FROM manacommunity.education_attendance_correction_requests r "
                        + "JOIN manacommunity.education_students s ON s.id=r.student_id AND s.institution_id=r.institution_id AND s.community_id=r.community_id "
                        + "JOIN manacommunity.app_user ru ON ru.id=r.requested_by LEFT JOIN manacommunity.app_user du ON du.id=r.decided_by "
                        + "WHERE r.institution_id=? AND r.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (!access.has(actor, institutionId, EducationPermission.ATTENDANCE_APPROVE)) {
            sql.append(" AND r.requested_by=?");
            args.add(access.user(actor));
        }
        if (status != null && !status.isBlank()) {
            String st = status.toUpperCase(Locale.ROOT);
            if (!REQUEST_STATES.contains(st)) throw bad("Invalid status filter");
            sql.append(" AND r.status=?");
            args.add(st);
        }
        sql.append(" ORDER BY (r.status='PENDING') DESC, r.created_at DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    @Transactional
    public Map<String, Object> decide(UserPrincipal actor, long institutionId, long requestId, Map<String, Object> body) {
        long cid = access.community(actor);
        long uid = access.user(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.ATTENDANCE_APPROVE);
        String decision = requiredText(body, "decision", 12).toUpperCase(Locale.ROOT);
        if (!Set.of("APPROVED", "REJECTED").contains(decision)) throw bad("decision must be APPROVED or REJECTED");
        String note = optionalText(body, "note", 500);
        if ("REJECTED".equals(decision) && note == null) throw bad("A note is required when rejecting a correction request");
        Map<String, Object> req = access.one(
                "SELECT * FROM manacommunity.education_attendance_correction_requests WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",
                requestId, institutionId, cid);
        if (!"PENDING".equals(req.get("status"))) throw bad("This request has already been " + String.valueOf(req.get("status")).toLowerCase(Locale.ROOT));
        if (((Number) req.get("requested_by")).longValue() == uid && !access.superAdmin(actor)) {
            throw forbidden("A request cannot be approved by the person who raised it");
        }
        if ("APPROVED".equals(decision)) {
            long recordId = ((Number) req.get("attendance_record_id")).longValue();
            Map<String, Object> record = access.one(
                    "SELECT id, status FROM manacommunity.education_attendance_records WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",
                    recordId, institutionId, cid);
            String previous = String.valueOf(record.get("status"));
            String requested = String.valueOf(req.get("requested_status"));
            if (!previous.equals(requested)) {
                jdbc.update("UPDATE manacommunity.education_attendance_records SET status=?,recorded_by=?,recorded_at=NOW() WHERE id=? AND community_id=?",
                        requested, uid, recordId, cid);
                jdbc.update(
                        "INSERT INTO manacommunity.education_attendance_audit(institution_id,community_id,attendance_record_id,student_id,timetable_entry_id,attendance_date,previous_status,new_status,reason,corrected_by) VALUES (?,?,?,?,?,?,?,?,?,?)",
                        institutionId, cid, recordId, req.get("student_id"), req.get("timetable_entry_id"), req.get("attendance_date"), previous, requested,
                        truncate("Approved request #" + requestId + ": " + req.get("reason"), 500), uid);
            }
        }
        jdbc.update("UPDATE manacommunity.education_attendance_correction_requests SET status=?,decided_by=?,decided_at=NOW(),decision_note=? WHERE id=? AND community_id=?",
                decision, uid, note, requestId, cid);
        access.notifyUser(institutionId, cid, ((Number) req.get("requested_by")).longValue(), "ATTENDANCE_CORRECTION_" + decision,
                "Attendance correction " + decision.toLowerCase(Locale.ROOT),
                "Your request for " + req.get("attendance_date") + " was " + decision.toLowerCase(Locale.ROOT) + (note == null ? "." : ": " + note),
                "ATTENDANCE_CORRECTION", requestId);
        return one(requestId, cid);
    }

    @Transactional
    public Map<String, Object> cancel(UserPrincipal actor, long institutionId, long requestId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        Map<String, Object> req = access.one(
                "SELECT * FROM manacommunity.education_attendance_correction_requests WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",
                requestId, institutionId, cid);
        if (((Number) req.get("requested_by")).longValue() != access.user(actor)) throw forbidden("Only the requester can cancel this request");
        if (!"PENDING".equals(req.get("status"))) throw bad("Only a pending request can be cancelled");
        jdbc.update("UPDATE manacommunity.education_attendance_correction_requests SET status='CANCELLED',decided_at=NOW() WHERE id=? AND community_id=?", requestId, cid);
        return one(requestId, cid);
    }

    private Map<String, Object> one(long id, long cid) {
        return access.one("SELECT * FROM manacommunity.education_attendance_correction_requests WHERE id=? AND community_id=?", id, cid);
    }

    private static LocalDate parseDate(Object raw, String key) {
        try {
            return LocalDate.parse(String.valueOf(raw).trim());
        } catch (Exception e) {
            throw bad(key + " must be YYYY-MM-DD");
        }
    }
}
