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
 * Connects an education institution to the platform HRM module so recruitment, appraisal and offboarding are not rebuilt.
 *
 * <p>Writes go through {@link EducationHrGateway} only. Reads query the HR tables directly but expose only what an
 * institution administrator needs (directory fields, open vacancies and applicant counts, appraisal progress counts and
 * pending offboarding tasks): no salaries, no ratings and no applicant contact details.
 */
@Service
@RequiredArgsConstructor
public class EducationHrBridgeService {
    private static final String MODULE = "HR_BRIDGE";
    private static final Set<String> EXIT_STATUSES = Set.of("RESIGNED", "TERMINATED", "RETIRED");

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;
    private final EducationHrGateway hr;

    private long admin(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        access.require(actor, institutionId, EducationPermission.HR_MANAGE);
        return cid;
    }

    private long linkedOrg(long institutionId, long cid) {
        List<Long> org = jdbc.queryForList("SELECT hr_organization_id FROM manacommunity.education_hr_links WHERE institution_id=? AND community_id=?", Long.class, institutionId, cid);
        if (org.isEmpty()) throw bad("Link this institution to an HR organisation first");
        return org.get(0);
    }

    // ------------------------------------------------------------------ link

    @Transactional
    public Map<String, Object> link(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = admin(actor, institutionId);
        long orgId = requiredLong(body, "hrOrganizationId");
        List<Map<String, Object>> org = jdbc.queryForList("SELECT id, organization_name FROM manacommunity.hr_organizations WHERE id=? AND community_id=? AND is_active=TRUE", orgId, cid);
        if (org.isEmpty()) throw bad("The HR organisation was not found in this community");
        try {
            jdbc.update("INSERT INTO manacommunity.education_hr_links(institution_id,community_id,hr_organization_id,linked_by) VALUES (?,?,?,?)", institutionId, cid, orgId, access.user(actor));
        } catch (DuplicateKeyException dup) {
            throw bad("This institution is already linked, or the HR organisation is linked to another institution");
        }
        return status(actor, institutionId);
    }

    @Transactional
    public Map<String, Object> unlink(UserPrincipal actor, long institutionId) {
        long cid = admin(actor, institutionId);
        jdbc.update("DELETE FROM manacommunity.education_staff_links WHERE institution_id=? AND community_id=?", institutionId, cid);
        jdbc.update("DELETE FROM manacommunity.education_hr_links WHERE institution_id=? AND community_id=?", institutionId, cid);
        return status(actor, institutionId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> status(UserPrincipal actor, long institutionId) {
        long cid = admin(actor, institutionId);
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> link = jdbc.queryForList("SELECT l.hr_organization_id, o.organization_name, l.linked_at FROM manacommunity.education_hr_links l "
                + "LEFT JOIN manacommunity.hr_organizations o ON o.id=l.hr_organization_id WHERE l.institution_id=? AND l.community_id=?", institutionId, cid);
        out.put("linked", !link.isEmpty());
        out.put("link", link.isEmpty() ? null : link.get(0));
        out.put("availableOrganisations", jdbc.queryForList("SELECT o.id, o.organization_name FROM manacommunity.hr_organizations o WHERE o.community_id=? AND o.is_active=TRUE "
                + "AND NOT EXISTS (SELECT 1 FROM manacommunity.education_hr_links l WHERE l.hr_organization_id=o.id) ORDER BY o.organization_name", cid));
        out.put("activeMembers", jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND status='ACTIVE'", Long.class, institutionId, cid));
        out.put("provisioned", jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_staff_links WHERE institution_id=? AND community_id=?", Long.class, institutionId, cid));
        return out;
    }

    // ------------------------------------------------------------------ provisioning / offboarding

    /** Creates HR employees (and so HR onboarding tasks) for the given members, or for every active member not yet linked. */
    @Transactional
    public Map<String, Object> provision(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = admin(actor, institutionId);
        long orgId = linkedOrg(institutionId, cid);
        String type = upper(body, "employmentType", "FULL_TIME");
        LocalDate joining = optionalDate(body, "joiningDate");
        Long designation = optionalLong(body, "designationId");
        Long department = optionalLong(body, "departmentId");
        Long branch = optionalLong(body, "branchId");
        List<Long> userIds = new ArrayList<>();
        if (body.get("userIds") instanceof List<?> raw && !raw.isEmpty()) {
            for (Object o : raw) userIds.add(o instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(o)));
        } else if (Boolean.TRUE.equals(body.get("allUnlinked"))) {
            userIds.addAll(jdbc.queryForList("SELECT m.user_id FROM manacommunity.education_institution_members m WHERE m.institution_id=? AND m.community_id=? AND m.status='ACTIVE' "
                    + "AND NOT EXISTS (SELECT 1 FROM manacommunity.education_staff_links s WHERE s.institution_id=m.institution_id AND s.user_id=m.user_id) ORDER BY m.user_id", Long.class, institutionId, cid));
        } else {
            throw bad("Send userIds, or allUnlinked=true");
        }
        if (userIds.size() > 200) throw bad("At most 200 staff can be provisioned at once");
        List<Map<String, Object>> created = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        for (Long userId : userIds) {
            List<Map<String, Object>> m = jdbc.queryForList("SELECT u.full_name, u.email, u.phone FROM manacommunity.education_institution_members mem JOIN manacommunity.app_user u ON u.id=mem.user_id "
                    + "WHERE mem.institution_id=? AND mem.community_id=? AND mem.user_id=? AND mem.status='ACTIVE'", institutionId, cid, userId);
            if (m.isEmpty()) {
                skipped.add(Map.of("userId", userId, "reason", "Not an active member of this institution"));
                continue;
            }
            Integer already = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_staff_links WHERE institution_id=? AND user_id=?", Integer.class, institutionId, userId);
            if (already != null && already > 0) {
                skipped.add(Map.of("userId", userId, "reason", "Already linked to an HR employee"));
                continue;
            }
            String full = String.valueOf(m.get(0).get("full_name") == null ? "Staff" : m.get(0).get("full_name")).trim();
            int space = full.indexOf(' ');
            String first = space < 0 ? full : full.substring(0, space);
            String last = space < 0 ? null : full.substring(space + 1).trim();
            String phone = m.get(0).get("phone") == null ? null : String.valueOf(m.get(0).get("phone"));
            if (phone != null && phone.length() > 15) phone = null;
            long employeeId = hr.createEmployee(orgId, cid, userId, first, last, (String) m.get(0).get("email"), phone, type, joining, designation, department, branch, access.user(actor));
            jdbc.update("INSERT INTO manacommunity.education_staff_links(institution_id,community_id,user_id,hr_employee_id,provisioned_by) VALUES (?,?,?,?,?)", institutionId, cid, userId, employeeId, access.user(actor));
            created.add(Map.of("userId", userId, "hrEmployeeId", employeeId));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("created", created);
        out.put("skipped", skipped);
        return out;
    }

    /** Starts HR offboarding for a staff member and removes their education access. */
    @Transactional
    public Map<String, Object> offboard(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = admin(actor, institutionId);
        long orgId = linkedOrg(institutionId, cid);
        long userId = requiredLong(body, "userId");
        String status = upper(body, "status", "RESIGNED");
        if (!EXIT_STATUSES.contains(status)) throw bad("status must be RESIGNED, TERMINATED or RETIRED");
        LocalDate exit = optionalDate(body, "exitDate");
        if (exit == null) exit = LocalDate.now().plusDays(30);
        if (userId == access.user(actor)) throw bad("You cannot offboard yourself");
        Map<String, Object> link = access.one("SELECT * FROM manacommunity.education_staff_links WHERE institution_id=? AND community_id=? AND user_id=? FOR UPDATE", institutionId, cid, userId);
        if (link.get("offboarding_started_at") != null) throw bad("Offboarding has already been started for this staff member");
        hr.startOffboarding(orgId, ((Number) link.get("hr_employee_id")).longValue(), status, exit);
        jdbc.update("UPDATE manacommunity.education_staff_links SET offboarding_started_at=NOW() WHERE id=? AND community_id=?", link.get("id"), cid);
        // Education access ends when the exit date is reached or immediately for a termination.
        if ("TERMINATED".equals(status) || !exit.isAfter(LocalDate.now())) {
            jdbc.update("UPDATE manacommunity.education_institution_members SET status='INACTIVE' WHERE institution_id=? AND community_id=? AND user_id=?", institutionId, cid, userId);
        }
        access.notifyUser(institutionId, cid, userId, "STAFF_OFFBOARDING", "Offboarding started", "Your exit process has started. Your last working day is " + exit + ".", "STAFF_LINK", ((Number) link.get("id")).longValue());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", userId);
        out.put("status", status);
        out.put("exitDate", exit.toString());
        out.put("accessEnded", "TERMINATED".equals(status) || !exit.isAfter(LocalDate.now()));
        return out;
    }

    // ------------------------------------------------------------------ read-through

    @Transactional(readOnly = true)
    public List<Map<String, Object>> directory(UserPrincipal actor, long institutionId) {
        long cid = admin(actor, institutionId);
        return jdbc.queryForList(
                "SELECT m.user_id, u.full_name, u.email, m.role, m.status AS member_status, e.id AS hr_employee_id, e.employee_code, e.employment_status, e.joining_date, e.exit_date, d.designation_name, (sl.id IS NOT NULL) AS linked "
                        + "FROM manacommunity.education_institution_members m JOIN manacommunity.app_user u ON u.id=m.user_id "
                        + "LEFT JOIN manacommunity.education_staff_links sl ON sl.institution_id=m.institution_id AND sl.user_id=m.user_id "
                        + "LEFT JOIN manacommunity.hr_employees e ON e.id=sl.hr_employee_id LEFT JOIN manacommunity.hr_designations d ON d.id=e.designation_id "
                        + "WHERE m.institution_id=? AND m.community_id=? ORDER BY u.full_name LIMIT 500", institutionId, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> vacancies(UserPrincipal actor, long institutionId) {
        long cid = admin(actor, institutionId);
        long orgId = linkedOrg(institutionId, cid);
        return jdbc.queryForList(
                "SELECT p.id, p.title, p.department, p.location, p.employment_type, p.openings, p.status, p.posted_date, p.closing_date, "
                        + "(SELECT COUNT(*) FROM manacommunity.hr_applicants a WHERE a.job_posting_id=p.id) AS applicants, "
                        + "(SELECT COUNT(*) FROM manacommunity.hr_applicants a WHERE a.job_posting_id=p.id AND a.status='APPLIED') AS new_applicants "
                        + "FROM manacommunity.hr_job_postings p WHERE p.organization_id=? ORDER BY (p.status='OPEN') DESC, p.posted_date DESC NULLS LAST, p.id DESC LIMIT 100", orgId);
    }

    /** Appraisal progress counts for linked education staff in the organisation's cycles; no ratings or comments. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> appraisals(UserPrincipal actor, long institutionId) {
        long cid = admin(actor, institutionId);
        long orgId = linkedOrg(institutionId, cid);
        return jdbc.queryForList(
                "SELECT c.id AS cycle_id, c.name, c.status AS cycle_status, c.period_start, c.period_end, c.appraisal_window_end, "
                        + "COUNT(f.id) AS forms, COUNT(f.id) FILTER (WHERE f.status='PENDING_SELF') AS pending_self, "
                        + "COUNT(f.id) FILTER (WHERE f.status NOT IN ('PENDING_SELF','COMPLETED','FINALIZED','FINALISED')) AS in_review, "
                        + "COUNT(f.id) FILTER (WHERE f.status IN ('COMPLETED','FINALIZED','FINALISED')) AS completed "
                        + "FROM manacommunity.hr_appraisal_cycles c LEFT JOIN manacommunity.hr_appraisal_forms f ON f.appraisal_cycle_id=c.id AND f.organization_id=c.organization_id "
                        + "AND f.employee_id IN (SELECT sl.hr_employee_id FROM manacommunity.education_staff_links sl WHERE sl.institution_id=? AND sl.community_id=?) "
                        + "WHERE c.organization_id=? GROUP BY c.id ORDER BY c.period_end DESC LIMIT 20", institutionId, cid, orgId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> pendingOffboarding(UserPrincipal actor, long institutionId) {
        long cid = admin(actor, institutionId);
        long orgId = linkedOrg(institutionId, cid);
        return jdbc.queryForList(
                "SELECT t.id, t.task_title, t.category, t.due_date, e.employee_code, e.first_name, e.last_name FROM manacommunity.hr_offboarding_tasks t "
                        + "JOIN manacommunity.hr_employees e ON e.id=t.employee_id WHERE t.organization_id=? AND t.is_completed=FALSE "
                        + "AND t.employee_id IN (SELECT sl.hr_employee_id FROM manacommunity.education_staff_links sl WHERE sl.institution_id=? AND sl.community_id=?) ORDER BY t.due_date NULLS LAST, t.id LIMIT 300",
                orgId, institutionId, cid);
    }

    /** Public careers list for a verified institution's microsite. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> publicVacancies(String code) {
        if (code == null || code.isBlank() || code.length() > 40) throw notFound("Institution not found");
        return jdbc.queryForList("SELECT * FROM manacommunity.education_public_vacancies(?)", code.trim());
    }
}
