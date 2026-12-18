package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Parent-teacher meeting scheduling.
 * Teachers (or administrators) publish slots; guardians book one slot per child; double booking is blocked by the
 * partial unique index {@code uq_edu_ptm_booking_one_active} plus a row lock on the slot.
 */
@Service
@RequiredArgsConstructor
public class EducationPtmService {
    private static final String MODULE = "PTM";

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;

    @Transactional
    public List<Map<String, Object>> createSlots(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.PTM_HOST);
        boolean admin = access.isAdmin(actor, institutionId);
        long teacher = body.get("teacherUserId") == null ? access.user(actor) : requiredLong(body, "teacherUserId");
        if (!admin && teacher != access.user(actor)) throw forbidden("Teachers may only publish their own meeting slots");
        Integer isTeacher = access.permissions().permissionsForUser(institutionId, cid, teacher).contains(EducationPermission.PTM_HOST) ? 1 : 0;
        if (isTeacher == null || isTeacher == 0) throw bad("teacherUserId must be an active teacher or administrator");
        LocalDate date = parseDate(body.get("slotDate"), "slotDate");
        if (date.isBefore(LocalDate.now())) throw bad("slotDate cannot be in the past");
        String mode = body.get("mode") == null ? "IN_PERSON" : body.get("mode").toString().toUpperCase(Locale.ROOT);
        if (!Set.of("IN_PERSON", "ONLINE").contains(mode)) throw bad("mode must be IN_PERSON or ONLINE");
        Long sectionId = body.get("sectionId") == null || body.get("sectionId").toString().isBlank() ? null : requiredLong(body, "sectionId");
        if (sectionId != null) {
            access.one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=?", sectionId, institutionId, cid);
        }
        List<LocalTime[]> windows = windows(body);
        List<Map<String, Object>> created = new ArrayList<>();
        for (LocalTime[] w : windows) {
            try {
                Long id = jdbc.queryForObject(
                        "INSERT INTO manacommunity.education_ptm_slots(institution_id,community_id,teacher_user_id,section_id,slot_date,starts_at,ends_at,mode,location,meeting_link,created_by) "
                                + "VALUES (?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                        Long.class, institutionId, cid, teacher, sectionId, Date.valueOf(date), Time.valueOf(w[0]), Time.valueOf(w[1]), mode,
                        optionalText(body, "location", 200), optionalText(body, "meetingLink", 500), access.user(actor));
                created.add(access.one("SELECT * FROM manacommunity.education_ptm_slots WHERE id=? AND community_id=?", id, cid));
            } catch (DuplicateKeyException dup) {
                throw bad("A slot already exists for this teacher at " + w[0]);
            }
        }
        return created;
    }

    /** Staff see every slot in range; guardians see open slots for their children's sections plus slots they have booked. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listSlots(UserPrincipal actor, long institutionId, LocalDate from, Long teacherUserId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        LocalDate start = from == null ? LocalDate.now() : from;
        StringBuilder sql = new StringBuilder(
                "SELECT s.*, u.email AS teacher_email, b.id AS booking_id, b.student_id AS booked_student_id, b.status AS booking_status "
                        + "FROM manacommunity.education_ptm_slots s JOIN manacommunity.app_user u ON u.id=s.teacher_user_id "
                        + "LEFT JOIN manacommunity.education_ptm_bookings b ON b.slot_id=s.id AND b.status IN ('BOOKED','COMPLETED','NO_SHOW') "
                        + "WHERE s.institution_id=? AND s.community_id=? AND s.slot_date>=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid, Date.valueOf(start)));
        if (access.isAdmin(actor, institutionId)) {
            // administrators: everything
        } else if (access.has(actor, institutionId, EducationPermission.PTM_HOST)) {
            sql.append(" AND s.teacher_user_id=?");
            args.add(access.user(actor));
        } else {
            sql.append(" AND s.status IN ('OPEN','BOOKED') AND (")
                    .append("b.guardian_user_id=? OR (s.status='OPEN' AND (s.section_id IS NULL OR EXISTS (")
                    .append("SELECT 1 FROM manacommunity.education_student_guardians g JOIN manacommunity.education_student_enrollments e ")
                    .append("ON e.student_id=g.student_id AND e.institution_id=g.institution_id AND e.community_id=g.community_id ")
                    .append("WHERE g.guardian_user_id=? AND g.institution_id=s.institution_id AND g.community_id=s.community_id ")
                    .append("AND g.status='ACTIVE' AND g.portal_access=TRUE AND e.status='ACTIVE' AND e.section_id=s.section_id))))");
            args.add(access.user(actor));
            args.add(access.user(actor));
        }
        if (teacherUserId != null) {
            sql.append(" AND s.teacher_user_id=?");
            args.add(teacherUserId);
        }
        sql.append(" ORDER BY s.slot_date, s.starts_at LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    @Transactional
    public Map<String, Object> book(UserPrincipal actor, long institutionId, long slotId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        long studentId = requiredLong(body, "studentId");
        if (!access.isGuardianOf(actor, institutionId, studentId)) {
            throw forbidden("Only a guardian with portal access can book a meeting for this student");
        }
        Map<String, Object> slot = access.one(
                "SELECT * FROM manacommunity.education_ptm_slots WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",
                slotId, institutionId, cid);
        if (!"OPEN".equals(slot.get("status"))) throw bad("This slot is no longer available");
        if (((Date) slot.get("slot_date")).toLocalDate().isBefore(LocalDate.now())) throw bad("This slot is in the past");
        if (slot.get("section_id") != null) {
            Integer inSection = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM manacommunity.education_student_enrollments WHERE institution_id=? AND community_id=? AND student_id=? AND section_id=? AND status='ACTIVE'",
                    Integer.class, institutionId, cid, studentId, ((Number) slot.get("section_id")).longValue());
            if (inSection == null || inSection == 0) throw bad("This slot is reserved for a different class section");
        }
        Integer already = jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_ptm_bookings b JOIN manacommunity.education_ptm_slots s ON s.id=b.slot_id "
                        + "WHERE b.institution_id=? AND b.community_id=? AND b.student_id=? AND b.status='BOOKED' AND s.teacher_user_id=? AND s.slot_date=?",
                Integer.class, institutionId, cid, studentId, slot.get("teacher_user_id"), slot.get("slot_date"));
        if (already != null && already > 0) throw bad("This student already has a meeting with that teacher on the same day");
        Long bookingId;
        try {
            bookingId = jdbc.queryForObject(
                    "INSERT INTO manacommunity.education_ptm_bookings(institution_id,community_id,slot_id,student_id,guardian_user_id,agenda) VALUES (?,?,?,?,?,?) RETURNING id",
                    Long.class, institutionId, cid, slotId, studentId, access.user(actor), optionalText(body, "agenda", 500));
        } catch (DuplicateKeyException dup) {
            throw bad("This slot was just booked by someone else");
        }
        jdbc.update("UPDATE manacommunity.education_ptm_slots SET status='BOOKED' WHERE id=? AND community_id=?", slotId, cid);
        access.notifyUser(institutionId, cid, ((Number) slot.get("teacher_user_id")).longValue(), "PTM_BOOKED",
                "Parent-teacher meeting booked", "A guardian booked your slot on " + slot.get("slot_date") + " at " + slot.get("starts_at") + ".",
                "PTM_BOOKING", bookingId);
        return booking(bookingId, cid);
    }

    @Transactional
    public Map<String, Object> cancelBooking(UserPrincipal actor, long institutionId, long bookingId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        Map<String, Object> b = access.one(
                "SELECT b.*, s.teacher_user_id, s.slot_date, s.starts_at FROM manacommunity.education_ptm_bookings b "
                        + "JOIN manacommunity.education_ptm_slots s ON s.id=b.slot_id WHERE b.id=? AND b.institution_id=? AND b.community_id=? FOR UPDATE OF b",
                bookingId, institutionId, cid);
        long uid = access.user(actor);
        boolean isGuardian = ((Number) b.get("guardian_user_id")).longValue() == uid;
        boolean isTeacher = ((Number) b.get("teacher_user_id")).longValue() == uid;
        if (!isGuardian && !isTeacher && !access.isAdmin(actor, institutionId)) throw forbidden("You cannot cancel this booking");
        if (!"BOOKED".equals(b.get("status"))) throw bad("Only an active booking can be cancelled");
        jdbc.update("UPDATE manacommunity.education_ptm_bookings SET status='CANCELLED',updated_at=NOW() WHERE id=? AND community_id=?", bookingId, cid);
        jdbc.update("UPDATE manacommunity.education_ptm_slots SET status='OPEN' WHERE id=? AND community_id=? AND slot_date>=CURRENT_DATE", ((Number) b.get("slot_id")).longValue(), cid);
        long notify = isGuardian ? ((Number) b.get("teacher_user_id")).longValue() : ((Number) b.get("guardian_user_id")).longValue();
        access.notifyUser(institutionId, cid, notify, "PTM_CANCELLED", "Parent-teacher meeting cancelled",
                "The meeting on " + b.get("slot_date") + " at " + b.get("starts_at") + " was cancelled.", "PTM_BOOKING", bookingId);
        return booking(bookingId, cid);
    }

    @Transactional
    public Map<String, Object> completeBooking(UserPrincipal actor, long institutionId, long bookingId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        Map<String, Object> b = access.one(
                "SELECT b.*, s.teacher_user_id FROM manacommunity.education_ptm_bookings b JOIN manacommunity.education_ptm_slots s ON s.id=b.slot_id "
                        + "WHERE b.id=? AND b.institution_id=? AND b.community_id=? FOR UPDATE OF b",
                bookingId, institutionId, cid);
        if (((Number) b.get("teacher_user_id")).longValue() != access.user(actor)) access.requireAdmin(actor, institutionId);
        if (!"BOOKED".equals(b.get("status"))) throw bad("Only an active booking can be completed");
        String outcome = body.get("outcome") == null ? "COMPLETED" : body.get("outcome").toString().toUpperCase(Locale.ROOT);
        if (!Set.of("COMPLETED", "NO_SHOW").contains(outcome)) throw bad("outcome must be COMPLETED or NO_SHOW");
        jdbc.update("UPDATE manacommunity.education_ptm_bookings SET status=?,outcome_notes=?,updated_at=NOW() WHERE id=? AND community_id=?",
                outcome, optionalText(body, "outcomeNotes", 1000), bookingId, cid);
        jdbc.update("UPDATE manacommunity.education_ptm_slots SET status='COMPLETED' WHERE id=? AND community_id=?", ((Number) b.get("slot_id")).longValue(), cid);
        return booking(bookingId, cid);
    }

    @Transactional
    public Map<String, Object> cancelSlot(UserPrincipal actor, long institutionId, long slotId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        Map<String, Object> slot = access.one(
                "SELECT * FROM manacommunity.education_ptm_slots WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", slotId, institutionId, cid);
        if (((Number) slot.get("teacher_user_id")).longValue() != access.user(actor)) access.requireAdmin(actor, institutionId);
        if ("COMPLETED".equals(slot.get("status"))) throw bad("A completed slot cannot be cancelled");
        List<Map<String, Object>> active = jdbc.queryForList(
                "SELECT id, guardian_user_id FROM manacommunity.education_ptm_bookings WHERE slot_id=? AND community_id=? AND status='BOOKED'", slotId, cid);
        for (Map<String, Object> a : active) {
            jdbc.update("UPDATE manacommunity.education_ptm_bookings SET status='CANCELLED',updated_at=NOW() WHERE id=? AND community_id=?", a.get("id"), cid);
            access.notifyUser(institutionId, cid, ((Number) a.get("guardian_user_id")).longValue(), "PTM_CANCELLED",
                    "Parent-teacher meeting cancelled", "The teacher cancelled the slot on " + slot.get("slot_date") + " at " + slot.get("starts_at") + ".",
                    "PTM_BOOKING", ((Number) a.get("id")).longValue());
        }
        jdbc.update("UPDATE manacommunity.education_ptm_slots SET status='CANCELLED' WHERE id=? AND community_id=?", slotId, cid);
        return access.one("SELECT * FROM manacommunity.education_ptm_slots WHERE id=? AND community_id=?", slotId, cid);
    }

    /** Guardian: own bookings. Teacher: bookings on own slots. Administrator: all upcoming/recent bookings. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> myBookings(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        String base = "SELECT b.*, s.slot_date, s.starts_at, s.ends_at, s.mode, s.location, s.meeting_link, s.teacher_user_id, s.section_id, "
                + "st.given_name, st.family_name, st.admission_number FROM manacommunity.education_ptm_bookings b "
                + "JOIN manacommunity.education_ptm_slots s ON s.id=b.slot_id "
                + "JOIN manacommunity.education_students st ON st.id=b.student_id AND st.institution_id=b.institution_id AND st.community_id=b.community_id "
                + "WHERE b.institution_id=? AND b.community_id=?";
        if (access.isAdmin(actor, institutionId)) {
            return jdbc.queryForList(base + " ORDER BY s.slot_date DESC, s.starts_at LIMIT 300", institutionId, cid);
        }
        if (access.has(actor, institutionId, EducationPermission.PTM_HOST)) {
            return jdbc.queryForList(base + " AND s.teacher_user_id=? ORDER BY s.slot_date DESC, s.starts_at LIMIT 300", institutionId, cid, access.user(actor));
        }
        return jdbc.queryForList(base + " AND b.guardian_user_id=? ORDER BY s.slot_date DESC, s.starts_at LIMIT 300", institutionId, cid, access.user(actor));
    }

    private Map<String, Object> booking(long id, long cid) {
        return access.one("SELECT * FROM manacommunity.education_ptm_bookings WHERE id=? AND community_id=?", id, cid);
    }

    /** Accepts either {startsAt,endsAt} or {slots:[{startsAt,endsAt}...]} (bulk publishing for one day). */
    private List<LocalTime[]> windows(Map<String, Object> body) {
        List<LocalTime[]> out = new ArrayList<>();
        Object raw = body.get("slots");
        if (raw instanceof List<?> list && !list.isEmpty()) {
            if (list.size() > 40) throw bad("At most 40 slots can be published at once");
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> m)) throw bad("Each slot must be an object with startsAt and endsAt");
                out.add(window(m.get("startsAt"), m.get("endsAt")));
            }
        } else {
            out.add(window(body.get("startsAt"), body.get("endsAt")));
        }
        return out;
    }

    private static LocalTime[] window(Object start, Object end) {
        try {
            LocalTime s = LocalTime.parse(String.valueOf(start).trim());
            LocalTime e = LocalTime.parse(String.valueOf(end).trim());
            if (!e.isAfter(s)) throw bad("endsAt must be after startsAt");
            return new LocalTime[]{s, e};
        } catch (java.time.format.DateTimeParseException ex) {
            throw bad("startsAt and endsAt must be HH:mm");
        }
    }

    private static LocalDate parseDate(Object raw, String key) {
        try {
            return LocalDate.parse(String.valueOf(raw).trim());
        } catch (Exception e) {
            throw bad(key + " must be YYYY-MM-DD");
        }
    }
}
