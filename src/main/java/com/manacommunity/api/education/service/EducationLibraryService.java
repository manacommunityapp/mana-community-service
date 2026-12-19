package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Library extras on top of {@link EducationCampusService}: late-return fines, book reservations with a hold queue,
 * and library settings. {@link #beforeIssue} / {@link #onBookReturned} are called by the existing issue/return flow.
 */
@Service
@RequiredArgsConstructor
public class EducationLibraryService {
    private static final String MODULE = "LIBRARY_PLUS";

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;
    private final EducationDashboardService dashboard;

    // ------------------------------------------------------------------ settings

    @Transactional(readOnly = true)
    public Map<String, Object> settings(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        if (access.roleOrNull(actor, institutionId) == null && !access.superAdmin(actor)) throw forbidden("Active institution membership is required");
        return loadSettings(institutionId, cid);
    }

    @Transactional
    public Map<String, Object> updateSettings(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.LIBRARY_MANAGE);
        Map<String, Object> cur = loadSettings(institutionId, cid);
        BigDecimal fine = body.containsKey("finePerDay") ? requiredDecimal(body, "finePerDay") : (BigDecimal) cur.get("fine_per_day");
        int grace = body.containsKey("graceDays") ? (int) requiredLong(body, "graceDays") : ((Number) cur.get("grace_days")).intValue();
        int hold = body.containsKey("reservationHoldDays") ? (int) requiredLong(body, "reservationHoldDays") : ((Number) cur.get("reservation_hold_days")).intValue();
        BigDecimal cap = body.containsKey("maxFinePerLoan") ? optionalDecimal(body, "maxFinePerLoan") : (BigDecimal) cur.get("max_fine_per_loan");
        if (fine.signum() < 0 || grace < 0 || hold < 1 || (cap != null && cap.signum() < 0)) throw bad("Settings must not be negative (hold days at least 1)");
        jdbc.update("INSERT INTO manacommunity.education_library_settings(institution_id,community_id,fine_per_day,grace_days,max_fine_per_loan,reservation_hold_days,updated_by) VALUES (?,?,?,?,?,?,?) "
                        + "ON CONFLICT (institution_id) DO UPDATE SET fine_per_day=EXCLUDED.fine_per_day,grace_days=EXCLUDED.grace_days,max_fine_per_loan=EXCLUDED.max_fine_per_loan,"
                        + "reservation_hold_days=EXCLUDED.reservation_hold_days,updated_by=EXCLUDED.updated_by,updated_at=NOW()",
                institutionId, cid, fine, grace, cap, hold, access.user(actor));
        return loadSettings(institutionId, cid);
    }

    private Map<String, Object> loadSettings(long institutionId, long cid) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT fine_per_day,grace_days,max_fine_per_loan,reservation_hold_days FROM manacommunity.education_library_settings WHERE institution_id=? AND community_id=?", institutionId, cid);
        if (!rows.isEmpty()) return rows.get(0);
        Map<String, Object> d = new java.util.LinkedHashMap<>();
        d.put("fine_per_day", new BigDecimal("1.00"));
        d.put("grace_days", 0);
        d.put("max_fine_per_loan", null);
        d.put("reservation_hold_days", 3);
        return d;
    }

    // ------------------------------------------------------------------ issue / return hooks

    /** Called inside the existing issue flow: a copy held for a READY reservation is only issuable to its holder. */
    @Transactional
    public void beforeIssue(long institutionId, long cid, long bookId, long studentId) {
        expireHolds(institutionId, cid, bookId);
        Map<String, Object> book = jdbc.queryForMap("SELECT copies_available FROM manacommunity.education_library_books WHERE id=?", bookId);
        int available = ((Number) book.get("copies_available")).intValue();
        Integer holds = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_library_reservations WHERE book_id=? AND community_id=? AND status='READY'", Integer.class, bookId, cid);
        Integer mine = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_library_reservations WHERE book_id=? AND community_id=? AND student_id=? AND status='READY'", Integer.class, bookId, cid, studentId);
        int held = holds == null ? 0 : holds;
        boolean holder = mine != null && mine > 0;
        if (!holder && available - held < 1) {
            throw bad("The available copies are on hold for reservations");
        }
    }

    @Transactional
    public void afterIssue(long institutionId, long cid, long bookId, long studentId, long loanId) {
        jdbc.update("UPDATE manacommunity.education_library_reservations SET status='FULFILLED',fulfilled_loan_id=? WHERE book_id=? AND community_id=? AND student_id=? AND status IN ('READY','QUEUED')",
                loanId, bookId, cid, studentId);
    }

    /** Called after a return: charge any late fine, then hand the freed copy to the next reservation. */
    @Transactional
    public void onBookReturned(long institutionId, long cid, long loanId) {
        Map<String, Object> loan = jdbc.queryForMap("SELECT * FROM manacommunity.education_library_loans WHERE id=? AND community_id=?", loanId, cid);
        Date returned = (Date) loan.get("returned_on");
        Date due = (Date) loan.get("due_on");
        if (returned != null && due != null) {
            Map<String, Object> s = loadSettings(institutionId, cid);
            long late = ChronoUnit.DAYS.between(due.toLocalDate(), returned.toLocalDate()) - ((Number) s.get("grace_days")).longValue();
            BigDecimal rate = (BigDecimal) s.get("fine_per_day");
            if (late > 0 && rate.signum() > 0) {
                BigDecimal amount = rate.multiply(BigDecimal.valueOf(late)).setScale(2, java.math.RoundingMode.HALF_UP);
                BigDecimal cap = (BigDecimal) s.get("max_fine_per_loan");
                if (cap != null && amount.compareTo(cap) > 0) amount = cap;
                long studentId = ((Number) loan.get("student_id")).longValue();
                jdbc.update("INSERT INTO manacommunity.education_library_fines(institution_id,community_id,loan_id,student_id,days_overdue,amount) VALUES (?,?,?,?,?,?) ON CONFLICT (loan_id) DO NOTHING",
                        institutionId, cid, loanId, studentId, (int) late, amount);
                dashboard.notifyParents(institutionId, cid, studentId, "LIBRARY_FINE", "Library late fine",
                        "A fine of " + amount + " was charged for a book returned " + late + " day(s) late.", "LIBRARY_LOAN", loanId);
            }
        }
        promoteQueue(institutionId, cid, ((Number) loan.get("book_id")).longValue());
    }

    // ------------------------------------------------------------------ reservations

    @Transactional
    public Map<String, Object> reserve(UserPrincipal actor, long institutionId, long bookId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        long studentId = requiredLong(body, "studentId");
        requireStaffOrGuardian(actor, institutionId, studentId);
        access.requireStudent(institutionId, cid, studentId);
        Map<String, Object> book = access.one(
                "SELECT * FROM manacommunity.education_library_books WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE FOR UPDATE", bookId, institutionId, cid);
        expireHolds(institutionId, cid, bookId);
        Integer activeLoan = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_library_loans WHERE book_id=? AND student_id=? AND community_id=? AND status='ISSUED'", Integer.class, bookId, studentId, cid);
        if (activeLoan != null && activeLoan > 0) throw bad("This student already has the book on loan");
        Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_library_reservations WHERE book_id=? AND community_id=? AND status IN ('QUEUED','READY')", Integer.class, bookId, cid);
        if (((Number) book.get("copies_available")).intValue() > 0 && (waiting == null || waiting == 0)) {
            throw bad("A copy is available now; ask the librarian to issue it instead of reserving");
        }
        try {
            Long id = jdbc.queryForObject("INSERT INTO manacommunity.education_library_reservations(institution_id,community_id,book_id,student_id,created_by) VALUES (?,?,?,?,?) RETURNING id",
                    Long.class, institutionId, cid, bookId, studentId, access.user(actor));
            return access.one("SELECT * FROM manacommunity.education_library_reservations WHERE id=? AND community_id=?", id, cid);
        } catch (DuplicateKeyException dup) {
            throw bad("This student already has an active reservation for the book");
        }
    }

    @Transactional
    public Map<String, Object> cancelReservation(UserPrincipal actor, long institutionId, long reservationId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        Map<String, Object> r = access.one("SELECT * FROM manacommunity.education_library_reservations WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", reservationId, institutionId, cid);
        requireStaffOrGuardian(actor, institutionId, ((Number) r.get("student_id")).longValue());
        if (!Set.of("QUEUED", "READY").contains(String.valueOf(r.get("status")))) throw bad("Only an active reservation can be cancelled");
        jdbc.update("UPDATE manacommunity.education_library_reservations SET status='CANCELLED' WHERE id=? AND community_id=?", reservationId, cid);
        if ("READY".equals(r.get("status"))) promoteQueue(institutionId, cid, ((Number) r.get("book_id")).longValue());
        return access.one("SELECT * FROM manacommunity.education_library_reservations WHERE id=? AND community_id=?", reservationId, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> reservations(UserPrincipal actor, long institutionId, Long studentId, String status) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        StringBuilder sql = new StringBuilder("SELECT r.*, b.title, s.given_name, s.family_name, s.admission_number FROM manacommunity.education_library_reservations r "
                + "JOIN manacommunity.education_library_books b ON b.id=r.book_id JOIN manacommunity.education_students s ON s.id=r.student_id AND s.institution_id=r.institution_id AND s.community_id=r.community_id "
                + "WHERE r.institution_id=? AND r.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (!access.has(actor, institutionId, EducationPermission.LIBRARY_MANAGE)) {
            sql.append(" AND EXISTS (SELECT 1 FROM manacommunity.education_student_guardians g WHERE g.student_id=r.student_id AND g.institution_id=r.institution_id AND g.community_id=r.community_id AND g.guardian_user_id=? AND g.status='ACTIVE' AND g.portal_access=TRUE)");
            args.add(access.user(actor));
        }
        if (studentId != null) {
            sql.append(" AND r.student_id=?");
            args.add(studentId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND r.status=?");
            args.add(status.toUpperCase(Locale.ROOT));
        }
        sql.append(" ORDER BY r.queued_at DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    // ------------------------------------------------------------------ fines / overdue

    @Transactional(readOnly = true)
    public List<Map<String, Object>> fines(UserPrincipal actor, long institutionId, Long studentId, String status) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        StringBuilder sql = new StringBuilder("SELECT f.*, b.title, s.given_name, s.family_name, s.admission_number FROM manacommunity.education_library_fines f "
                + "JOIN manacommunity.education_library_loans l ON l.id=f.loan_id JOIN manacommunity.education_library_books b ON b.id=l.book_id "
                + "JOIN manacommunity.education_students s ON s.id=f.student_id AND s.institution_id=f.institution_id AND s.community_id=f.community_id "
                + "WHERE f.institution_id=? AND f.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (!access.has(actor, institutionId, EducationPermission.LIBRARY_MANAGE)) {
            sql.append(" AND EXISTS (SELECT 1 FROM manacommunity.education_student_guardians g WHERE g.student_id=f.student_id AND g.institution_id=f.institution_id AND g.community_id=f.community_id AND g.guardian_user_id=? AND g.status='ACTIVE' AND g.portal_access=TRUE)");
            args.add(access.user(actor));
        }
        if (studentId != null) {
            sql.append(" AND f.student_id=?");
            args.add(studentId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND f.status=?");
            args.add(status.toUpperCase(Locale.ROOT));
        }
        sql.append(" ORDER BY f.created_at DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    @Transactional
    public Map<String, Object> settleFine(UserPrincipal actor, long institutionId, long fineId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        String outcome = upper(body, "status", "");
        if (!Set.of("PAID", "WAIVED").contains(outcome)) throw bad("status must be PAID or WAIVED");
        if ("WAIVED".equals(outcome)) access.requireAdmin(actor, institutionId);
        else access.require(actor, institutionId, EducationPermission.LIBRARY_MANAGE);
        Map<String, Object> f = access.one("SELECT * FROM manacommunity.education_library_fines WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", fineId, institutionId, cid);
        if (!"PENDING".equals(f.get("status"))) throw bad("This fine is already " + String.valueOf(f.get("status")).toLowerCase(Locale.ROOT));
        jdbc.update("UPDATE manacommunity.education_library_fines SET status=?,settled_at=NOW(),settled_by=?,note=? WHERE id=? AND community_id=?",
                outcome, access.user(actor), optionalText(body, "note", 300), fineId, cid);
        return access.one("SELECT * FROM manacommunity.education_library_fines WHERE id=? AND community_id=?", fineId, cid);
    }

    /** Loans past their due date with the fine that would be charged if returned today. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> overdue(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.LIBRARY_MANAGE);
        Map<String, Object> s = loadSettings(institutionId, cid);
        BigDecimal rate = (BigDecimal) s.get("fine_per_day");
        int grace = ((Number) s.get("grace_days")).intValue();
        BigDecimal cap = (BigDecimal) s.get("max_fine_per_loan");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT l.id AS loan_id, l.due_on, b.title, st.given_name, st.family_name, st.admission_number, (CURRENT_DATE - l.due_on) AS days_late "
                        + "FROM manacommunity.education_library_loans l JOIN manacommunity.education_library_books b ON b.id=l.book_id "
                        + "JOIN manacommunity.education_students st ON st.id=l.student_id AND st.institution_id=l.institution_id AND st.community_id=l.community_id "
                        + "WHERE l.institution_id=? AND l.community_id=? AND l.status='ISSUED' AND l.due_on<CURRENT_DATE ORDER BY l.due_on LIMIT 300",
                institutionId, cid);
        for (Map<String, Object> r : rows) {
            long chargeable = Math.max(0, ((Number) r.get("days_late")).longValue() - grace);
            BigDecimal projected = rate.multiply(BigDecimal.valueOf(chargeable)).setScale(2, java.math.RoundingMode.HALF_UP);
            if (cap != null && projected.compareTo(cap) > 0) projected = cap;
            r.put("projected_fine", projected);
        }
        return rows;
    }

    // ------------------------------------------------------------------ queue helpers

    private void expireHolds(long institutionId, long cid, long bookId) {
        int expired = jdbc.update("UPDATE manacommunity.education_library_reservations SET status='EXPIRED' WHERE book_id=? AND community_id=? AND status='READY' AND hold_until<CURRENT_DATE", bookId, cid);
        if (expired > 0) promoteQueue(institutionId, cid, bookId);
    }

    /** Marks as READY as many queued reservations as there are free, un-held copies and notifies the guardians. */
    private void promoteQueue(long institutionId, long cid, long bookId) {
        Map<String, Object> book = jdbc.queryForMap("SELECT copies_available FROM manacommunity.education_library_books WHERE id=?", bookId);
        Integer ready = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_library_reservations WHERE book_id=? AND community_id=? AND status='READY'", Integer.class, bookId, cid);
        int free = ((Number) book.get("copies_available")).intValue() - (ready == null ? 0 : ready);
        if (free <= 0) return;
        int hold = ((Number) loadSettings(institutionId, cid).get("reservation_hold_days")).intValue();
        List<Map<String, Object>> next = jdbc.queryForList(
                "SELECT id, student_id FROM manacommunity.education_library_reservations WHERE book_id=? AND community_id=? AND status='QUEUED' ORDER BY queued_at, id LIMIT ?", bookId, cid, free);
        for (Map<String, Object> n : next) {
            jdbc.update("UPDATE manacommunity.education_library_reservations SET status='READY',ready_at=NOW(),hold_until=? WHERE id=?", Date.valueOf(LocalDate.now().plusDays(hold)), n.get("id"));
            dashboard.notifyParents(institutionId, cid, ((Number) n.get("student_id")).longValue(), "LIBRARY_RESERVATION", "Reserved book is ready",
                    "Your reserved book is ready to collect and is held for " + hold + " day(s).", "LIBRARY_RESERVATION", ((Number) n.get("id")).longValue());
        }
    }

    private void requireStaffOrGuardian(UserPrincipal actor, long institutionId, long studentId) {
        if (access.has(actor, institutionId, EducationPermission.LIBRARY_MANAGE)) return;
        if (!access.isGuardianOf(actor, institutionId, studentId)) throw forbidden("Only the librarian or a guardian of the student can do this");
    }
}
