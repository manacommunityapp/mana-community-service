package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Complaint / grievance workflow on top of {@code education_support_tickets}:
 * SLA due date by priority, assignment, threaded comments (with internal staff notes) and overdue escalation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EducationComplaintService {
    private static final String MODULE = "COMPLAINTS";
    private static final Set<String> PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH");
    private static final Set<String> STATUSES = Set.of("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED");

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;

    /** SLA hours by priority; shared with the legacy ticket endpoint so both flows get a due date. */
    public static int slaHours(String priority) {
        return switch (priority == null ? "MEDIUM" : priority.toUpperCase(Locale.ROOT)) {
            case "HIGH" -> 24;
            case "LOW" -> 168;
            default -> 72;
        };
    }

    @Transactional
    public Map<String, Object> create(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        long uid = access.user(actor);
        gate.requireModule(institutionId, cid, MODULE);
        String priority = body.get("priority") == null ? "MEDIUM" : body.get("priority").toString().toUpperCase(Locale.ROOT);
        if (!PRIORITIES.contains(priority)) throw bad("priority must be LOW, MEDIUM or HIGH");
        Long studentId = body.get("studentId") == null || body.get("studentId").toString().isBlank() ? null : requiredLong(body, "studentId");
        String role = access.superAdmin(actor) ? "ADMIN" : access.roleOrNull(actor, institutionId);
        if (studentId != null && role == null && !access.isGuardianOf(actor, institutionId, studentId)) {
            throw forbidden("You can only raise a complaint about a student you are a guardian of");
        }
        if (role == null && studentId == null && !hasGuardianLink(institutionId, cid, uid)) {
            throw forbidden("Only institution members and guardians can raise complaints");
        }
        if (studentId != null) access.requireStudent(institutionId, cid, studentId);
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_support_tickets(institution_id,community_id,requester_user_id,category,subject,description,priority,student_id,due_at) "
                        + "VALUES (?,?,?,?,?,?,?,?, NOW() + (? || ' hours')::interval) RETURNING id",
                Long.class, institutionId, cid, uid,
                body.get("category") == null ? "GENERAL" : body.get("category").toString().trim().toUpperCase(Locale.ROOT),
                requiredText(body, "subject", 180), requiredText(body, "description", 1500), priority, studentId, String.valueOf(slaHours(priority)));
        for (Long adminId : access.administratorIds(institutionId, cid)) {
            if (adminId != uid) {
                access.notifyUser(institutionId, cid, adminId, "COMPLAINT_RAISED", "New complaint: " + requiredText(body, "subject", 180),
                        truncate(requiredText(body, "description", 1500), 300), "SUPPORT_TICKET", id);
            }
        }
        return ticket(id, cid);
    }

    /** Administrators see every complaint; the assignee sees theirs; everyone else only what they raised. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UserPrincipal actor, long institutionId, String status, boolean mine) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        StringBuilder sql = new StringBuilder(
                "SELECT t.*, (t.due_at < NOW() AND t.status IN ('OPEN','IN_PROGRESS')) AS overdue, "
                        + "ru.email AS requester_email, au.email AS assignee_email FROM manacommunity.education_support_tickets t "
                        + "JOIN manacommunity.app_user ru ON ru.id=t.requester_user_id LEFT JOIN manacommunity.app_user au ON au.id=t.assignee_user_id "
                        + "WHERE t.institution_id=? AND t.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (mine || !access.has(actor, institutionId, EducationPermission.COMPLAINTS_MANAGE)) {
            sql.append(" AND (t.requester_user_id=? OR t.assignee_user_id=?)");
            args.add(access.user(actor));
            args.add(access.user(actor));
        }
        if (status != null && !status.isBlank()) {
            String st = status.toUpperCase(Locale.ROOT);
            if (!STATUSES.contains(st)) throw bad("Invalid status filter");
            sql.append(" AND t.status=?");
            args.add(st);
        }
        sql.append(" ORDER BY (t.status IN ('OPEN','IN_PROGRESS')) DESC, t.due_at NULLS LAST, t.created_at DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    @Transactional
    public Map<String, Object> assign(UserPrincipal actor, long institutionId, long ticketId, Map<String, Object> body) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.COMPLAINTS_MANAGE);
        long assignee = requiredLong(body, "assigneeUserId");
        Integer member = jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",
                Integer.class, institutionId, cid, assignee);
        if (member == null || member == 0) throw bad("assigneeUserId must be an active institution member");
        Map<String, Object> t = access.one(
                "SELECT * FROM manacommunity.education_support_tickets WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", ticketId, institutionId, cid);
        if (Set.of("RESOLVED", "CLOSED").contains(String.valueOf(t.get("status")))) throw bad("A resolved or closed complaint cannot be reassigned");
        jdbc.update("UPDATE manacommunity.education_support_tickets SET assignee_user_id=?,status=CASE WHEN status='OPEN' THEN 'IN_PROGRESS' ELSE status END,updated_at=NOW() WHERE id=? AND community_id=?",
                assignee, ticketId, cid);
        access.notifyUser(institutionId, cid, assignee, "COMPLAINT_ASSIGNED", "Complaint assigned to you", String.valueOf(t.get("subject")), "SUPPORT_TICKET", ticketId);
        return ticket(ticketId, cid);
    }

    @Transactional
    public Map<String, Object> comment(UserPrincipal actor, long institutionId, long ticketId, Map<String, Object> body) {
        long cid = access.community(actor);
        long uid = access.user(actor);
        gate.requireModule(institutionId, cid, MODULE);
        Map<String, Object> t = access.one(
                "SELECT * FROM manacommunity.education_support_tickets WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", ticketId, institutionId, cid);
        boolean requester = ((Number) t.get("requester_user_id")).longValue() == uid;
        boolean assignee = t.get("assignee_user_id") != null && ((Number) t.get("assignee_user_id")).longValue() == uid;
        boolean admin = access.has(actor, institutionId, EducationPermission.COMPLAINTS_MANAGE);
        if (!requester && !assignee && !admin) throw forbidden("You cannot comment on this complaint");
        boolean staff = assignee || admin;
        boolean internal = staff && Boolean.TRUE.equals(body.get("internalNote"));
        if (Set.of("CLOSED").contains(String.valueOf(t.get("status")))) throw bad("This complaint is closed");
        Long id = jdbc.queryForObject(
                "INSERT INTO manacommunity.education_ticket_comments(institution_id,community_id,ticket_id,author_user_id,body,internal_note) VALUES (?,?,?,?,?,?) RETURNING id",
                Long.class, institutionId, cid, ticketId, uid, requiredText(body, "body", 1500), internal);
        if (staff && t.get("first_response_at") == null && !internal) {
            jdbc.update("UPDATE manacommunity.education_support_tickets SET first_response_at=NOW(),updated_at=NOW() WHERE id=? AND community_id=?", ticketId, cid);
        }
        if (!internal) {
            long target = staff ? ((Number) t.get("requester_user_id")).longValue()
                    : (t.get("assignee_user_id") != null ? ((Number) t.get("assignee_user_id")).longValue() : 0L);
            if (target > 0 && target != uid) {
                access.notifyUser(institutionId, cid, target, "COMPLAINT_REPLY", "Update on: " + t.get("subject"),
                        truncate(requiredText(body, "body", 1500), 300), "SUPPORT_TICKET", ticketId);
            }
        }
        return access.one("SELECT * FROM manacommunity.education_ticket_comments WHERE id=? AND community_id=?", id, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> comments(UserPrincipal actor, long institutionId, long ticketId) {
        long cid = access.community(actor);
        long uid = access.user(actor);
        gate.requireModule(institutionId, cid, MODULE);
        Map<String, Object> t = access.one(
                "SELECT requester_user_id, assignee_user_id FROM manacommunity.education_support_tickets WHERE id=? AND institution_id=? AND community_id=?", ticketId, institutionId, cid);
        boolean requester = ((Number) t.get("requester_user_id")).longValue() == uid;
        boolean assignee = t.get("assignee_user_id") != null && ((Number) t.get("assignee_user_id")).longValue() == uid;
        boolean staff = assignee || access.has(actor, institutionId, EducationPermission.COMPLAINTS_MANAGE);
        if (!requester && !staff) throw forbidden("You cannot view this complaint");
        return jdbc.queryForList(
                "SELECT c.*, u.email AS author_email FROM manacommunity.education_ticket_comments c JOIN manacommunity.app_user u ON u.id=c.author_user_id "
                        + "WHERE c.institution_id=? AND c.community_id=? AND c.ticket_id=?" + (staff ? "" : " AND c.internal_note=FALSE") + " ORDER BY c.created_at",
                institutionId, cid, ticketId);
    }

    /**
     * Escalates every overdue open complaint of one tenant: stamps {@code escalated_at} once and notifies administrators.
     * Called by {@link EducationComplaintEscalationScheduler} inside a tenant-scoped transaction.
     */
    @Transactional
    public int escalateOverdue(long institutionId, long communityId) {
        List<Map<String, Object>> overdue = jdbc.queryForList(
                "UPDATE manacommunity.education_support_tickets SET escalated_at=NOW(),updated_at=NOW() "
                        + "WHERE institution_id=? AND community_id=? AND status IN ('OPEN','IN_PROGRESS') AND due_at IS NOT NULL AND due_at<NOW() AND escalated_at IS NULL "
                        + "RETURNING id, subject, priority",
                institutionId, communityId);
        List<Long> admins = access.administratorIds(institutionId, communityId);
        for (Map<String, Object> t : overdue) {
            for (Long adminId : admins) {
                access.notifyUser(institutionId, communityId, adminId, "COMPLAINT_ESCALATED", "Complaint past its SLA",
                        t.get("priority") + " priority complaint is overdue: " + t.get("subject"), "SUPPORT_TICKET", ((Number) t.get("id")).longValue());
            }
        }
        return overdue.size();
    }

    private boolean hasGuardianLink(long institutionId, long cid, long uid) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND guardian_user_id=? AND status='ACTIVE'",
                Integer.class, institutionId, cid, uid);
        return n != null && n > 0;
    }

    private Map<String, Object> ticket(long id, long cid) {
        return access.one("SELECT * FROM manacommunity.education_support_tickets WHERE id=? AND community_id=?", id, cid);
    }
}
