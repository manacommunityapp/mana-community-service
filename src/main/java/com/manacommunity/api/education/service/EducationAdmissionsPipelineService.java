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
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Admissions pipeline extras on top of the existing enquiries: entrance tests and interviews, a document checklist per
 * applicant, a follow-up log, and one pipeline view that flags pending documents and overdue follow-ups.
 */
@Service
@RequiredArgsConstructor
public class EducationAdmissionsPipelineService {
    private static final String MODULE = "ADMISSIONS_PLUS";
    private static final Set<String> TEST_STATUS = Set.of("SCHEDULED", "COMPLETED", "NO_SHOW", "CANCELLED");
    private static final Set<String> DOC_STATUS = Set.of("REQUIRED", "RECEIVED", "VERIFIED", "REJECTED");

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;

    private long admin(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.ADMISSIONS_MANAGE);
        return cid;
    }

    private Map<String, Object> enquiry(long institutionId, long cid, long enquiryId) {
        return access.one("SELECT * FROM manacommunity.education_admission_enquiries WHERE id=? AND institution_id=? AND community_id=?", enquiryId, institutionId, cid);
    }

    // ------------------------------------------------------------------ tests & interviews

    @Transactional
    public Map<String, Object> scheduleTest(UserPrincipal actor, long institutionId, long enquiryId, Map<String, Object> body) {
        long cid = admin(actor, institutionId);
        Map<String, Object> enq = enquiry(institutionId, cid, enquiryId);
        if (Set.of("ADMITTED", "CLOSED").contains(String.valueOf(enq.get("status")))) throw bad("This enquiry is already " + String.valueOf(enq.get("status")).toLowerCase(Locale.ROOT));
        String kind = upper(body, "kind", "");
        if (!Set.of("ENTRANCE_TEST", "INTERVIEW").contains(kind)) throw bad("kind must be ENTRANCE_TEST or INTERVIEW");
        Timestamp at = timestamp(body.get("scheduledAt"));
        if (at.before(new Timestamp(System.currentTimeMillis() - 60_000L))) throw bad("scheduledAt must be in the future");
        BigDecimal max = optionalDecimal(body, "maxScore");
        if (max != null && max.signum() <= 0) throw bad("maxScore must be positive");
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_admission_tests(institution_id,community_id,enquiry_id,kind,scheduled_at,venue,max_score,created_by) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, enquiryId, kind, at, optionalText(body, "venue", 200), max, access.user(actor));
        return access.one("SELECT * FROM manacommunity.education_admission_tests WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional
    public Map<String, Object> recordTestOutcome(UserPrincipal actor, long institutionId, long testId, Map<String, Object> body) {
        long cid = admin(actor, institutionId);
        Map<String, Object> t = access.one("SELECT * FROM manacommunity.education_admission_tests WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", testId, institutionId, cid);
        if (!"SCHEDULED".equals(t.get("status"))) throw bad("Only a scheduled test or interview can be updated");
        String status = upper(body, "status", "COMPLETED");
        if (!TEST_STATUS.contains(status) || "SCHEDULED".equals(status)) throw bad("status must be COMPLETED, NO_SHOW or CANCELLED");
        BigDecimal score = optionalDecimal(body, "score");
        String result = body.get("result") == null ? null : upper(body, "result", "");
        if (result != null && !Set.of("PASS", "FAIL", "WAITLIST").contains(result)) throw bad("result must be PASS, FAIL or WAITLIST");
        if ("COMPLETED".equals(status) && score == null && result == null) throw bad("Record a score or a result for a completed test");
        if (!"COMPLETED".equals(status) && (score != null || result != null)) throw bad("Score and result apply only to a completed test");
        BigDecimal max = (BigDecimal) t.get("max_score");
        if (score != null && (score.signum() < 0 || (max != null && score.compareTo(max) > 0))) throw bad("score must be between 0 and the maximum score");
        jdbc.update("UPDATE manacommunity.education_admission_tests SET status=?,score=?,result=?,notes=COALESCE(?,notes),updated_at=NOW() WHERE id=? AND community_id=?",
                status, score, result, optionalText(body, "notes", 1000), testId, cid);
        return access.one("SELECT * FROM manacommunity.education_admission_tests WHERE id=? AND community_id=?", testId, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> tests(UserPrincipal actor, long institutionId, Long enquiryId, String status) {
        long cid = admin(actor, institutionId);
        StringBuilder sql = new StringBuilder("SELECT t.*, e.applicant_name, e.enquiry_code, e.target_class_name FROM manacommunity.education_admission_tests t "
                + "JOIN manacommunity.education_admission_enquiries e ON e.id=t.enquiry_id WHERE t.institution_id=? AND t.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (enquiryId != null) {
            sql.append(" AND t.enquiry_id=?");
            args.add(enquiryId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND t.status=?");
            args.add(status.toUpperCase(Locale.ROOT));
        }
        sql.append(" ORDER BY t.scheduled_at DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    // ------------------------------------------------------------------ document checklist

    @Transactional
    public Map<String, Object> setDocument(UserPrincipal actor, long institutionId, long enquiryId, Map<String, Object> body) {
        long cid = admin(actor, institutionId);
        enquiry(institutionId, cid, enquiryId);
        String docType = requiredText(body, "docType", 60).toUpperCase(Locale.ROOT);
        String status = upper(body, "status", "REQUIRED");
        if (!DOC_STATUS.contains(status)) throw bad("status must be REQUIRED, RECEIVED, VERIFIED or REJECTED");
        if ("REJECTED".equals(status) && optionalText(body, "note", 300) == null) throw bad("A note is required when rejecting a document");
        jdbc.update("INSERT INTO manacommunity.education_admission_documents(institution_id,community_id,enquiry_id,doc_type,status,note,updated_by) VALUES (?,?,?,?,?,?,?) "
                        + "ON CONFLICT (enquiry_id,doc_type) DO UPDATE SET status=EXCLUDED.status,note=EXCLUDED.note,updated_by=EXCLUDED.updated_by,updated_at=NOW()",
                institutionId, cid, enquiryId, docType, status, optionalText(body, "note", 300), access.user(actor));
        return access.one("SELECT * FROM manacommunity.education_admission_documents WHERE enquiry_id=? AND doc_type=? AND community_id=?", enquiryId, docType, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> documents(UserPrincipal actor, long institutionId, long enquiryId) {
        long cid = admin(actor, institutionId);
        enquiry(institutionId, cid, enquiryId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_admission_documents WHERE institution_id=? AND community_id=? AND enquiry_id=? ORDER BY doc_type", institutionId, cid, enquiryId);
    }

    // ------------------------------------------------------------------ follow-ups

    @Transactional
    public Map<String, Object> addFollowup(UserPrincipal actor, long institutionId, long enquiryId, Map<String, Object> body) {
        long cid = admin(actor, institutionId);
        enquiry(institutionId, cid, enquiryId);
        LocalDate due = requiredDate(body, "dueOn");
        Long id = jdbc.queryForObject("INSERT INTO manacommunity.education_admission_followups(institution_id,community_id,enquiry_id,due_on,note,created_by) VALUES (?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, enquiryId, Date.valueOf(due), optionalText(body, "note", 500), access.user(actor));
        syncNextFollowUp(institutionId, cid, enquiryId);
        return access.one("SELECT * FROM manacommunity.education_admission_followups WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional
    public Map<String, Object> completeFollowup(UserPrincipal actor, long institutionId, long followupId) {
        long cid = admin(actor, institutionId);
        Map<String, Object> f = access.one("SELECT * FROM manacommunity.education_admission_followups WHERE id=? AND institution_id=? AND community_id=?", followupId, institutionId, cid);
        jdbc.update("UPDATE manacommunity.education_admission_followups SET completed_at=COALESCE(completed_at,NOW()) WHERE id=? AND community_id=?", followupId, cid);
        syncNextFollowUp(institutionId, cid, ((Number) f.get("enquiry_id")).longValue());
        return access.one("SELECT * FROM manacommunity.education_admission_followups WHERE id=? AND community_id=?", followupId, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> followups(UserPrincipal actor, long institutionId, long enquiryId) {
        long cid = admin(actor, institutionId);
        enquiry(institutionId, cid, enquiryId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_admission_followups WHERE institution_id=? AND community_id=? AND enquiry_id=? ORDER BY due_on", institutionId, cid, enquiryId);
    }

    /** Keeps the enquiry's own follow_up_on equal to its earliest open follow-up so existing screens stay accurate. */
    private void syncNextFollowUp(long institutionId, long cid, long enquiryId) {
        jdbc.update("UPDATE manacommunity.education_admission_enquiries SET follow_up_on=(SELECT MIN(due_on) FROM manacommunity.education_admission_followups WHERE enquiry_id=? AND completed_at IS NULL),updated_at=NOW() "
                + "WHERE id=? AND institution_id=? AND community_id=?", enquiryId, enquiryId, institutionId, cid);
    }

    // ------------------------------------------------------------------ pipeline view

    /** One row per open enquiry with flags: documents still outstanding, next test, and overdue follow-up. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> pipeline(UserPrincipal actor, long institutionId, boolean onlyFlagged) {
        long cid = admin(actor, institutionId);
        String sql = "SELECT * FROM (SELECT e.id, e.enquiry_code, e.applicant_name, e.guardian_name, e.phone, e.target_class_name, e.status, e.follow_up_on, "
                + "(SELECT COUNT(*) FROM manacommunity.education_admission_documents d WHERE d.enquiry_id=e.id AND d.status IN ('REQUIRED','REJECTED')) AS pending_documents, "
                + "(SELECT COUNT(*) FROM manacommunity.education_admission_documents d WHERE d.enquiry_id=e.id) AS tracked_documents, "
                + "(SELECT MIN(t.scheduled_at) FROM manacommunity.education_admission_tests t WHERE t.enquiry_id=e.id AND t.status='SCHEDULED') AS next_test_at, "
                + "(SELECT t.result FROM manacommunity.education_admission_tests t WHERE t.enquiry_id=e.id AND t.status='COMPLETED' AND t.result IS NOT NULL ORDER BY t.scheduled_at DESC LIMIT 1) AS latest_result, "
                + "(e.follow_up_on IS NOT NULL AND e.follow_up_on < CURRENT_DATE) AS follow_up_overdue "
                + "FROM manacommunity.education_admission_enquiries e WHERE e.institution_id=? AND e.community_id=? AND e.status NOT IN ('ADMITTED','CLOSED')) p "
                + (onlyFlagged ? "WHERE pending_documents > 0 OR follow_up_overdue " : "")
                + "ORDER BY follow_up_overdue DESC, follow_up_on NULLS LAST, id DESC LIMIT 300";
        return jdbc.queryForList(sql, institutionId, cid);
    }

    private static Timestamp timestamp(Object raw) {
        try {
            return Timestamp.from(OffsetDateTime.parse(String.valueOf(raw).trim()).toInstant());
        } catch (Exception e) {
            throw bad("scheduledAt must be an ISO-8601 timestamp with offset");
        }
    }
}
