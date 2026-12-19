package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Management dashboard across campuses (branches). One grouped query per block, whatever the number of campuses.
 *
 * <p>Scope: a member with campus rows sees only those campuses; everyone else sees all. Each block is shown only to people holding the
 * matching permission, so an accountant sees finance figures only. Items that belong to the whole institution rather than one campus
 * (purchase approvals, complaints, document signatures) appear only in an unscoped, all-campus view.
 */
@Service
@RequiredArgsConstructor
public class EducationCampusDashboardService {
    private static final String MODULE = "REPORTS";

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;

    @Transactional(readOnly = true)
    public Map<String, Object> dashboard(UserPrincipal actor, long institutionId, Long branchId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        boolean view = access.has(actor, institutionId, EducationPermission.DASHBOARD_VIEW);
        boolean finance = access.has(actor, institutionId, EducationPermission.DASHBOARD_FINANCE);
        if (!view && !finance) throw forbidden("Permission required: " + EducationPermission.DASHBOARD_VIEW.label());

        List<Map<String, Object>> all = jdbc.queryForList("SELECT id, code, name FROM manacommunity.education_branches WHERE institution_id=? AND community_id=? ORDER BY name", institutionId, cid);
        Set<Long> scope = access.permissions().branchScope(actor, institutionId);
        List<Map<String, Object>> visible = all.stream().filter(b -> scope.isEmpty() || scope.contains(((Number) b.get("id")).longValue())).collect(Collectors.toList());
        if (visible.isEmpty()) throw forbidden("No campus is assigned to you");
        List<Map<String, Object>> selected = visible;
        if (branchId != null) {
            selected = visible.stream().filter(b -> ((Number) b.get("id")).longValue() == branchId).collect(Collectors.toList());
            if (selected.isEmpty()) throw forbidden("You do not have access to this campus");
        }
        boolean allCampuses = branchId == null && scope.isEmpty();
        String ids = selected.stream().map(b -> String.valueOf(((Number) b.get("id")).longValue())).collect(Collectors.joining(","));

        Map<Long, Map<String, Object>> rows = new LinkedHashMap<>();
        for (Map<String, Object> b : selected) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("branchId", b.get("id"));
            r.put("name", b.get("name"));
            rows.put(((Number) b.get("id")).longValue(), r);
        }

        if (view) {
            students(rows, institutionId, cid, ids);
            attendance(rows, institutionId, cid, ids);
            staffAttendance(rows, institutionId, cid, ids);
            exams(rows, institutionId, cid, ids);
        }
        if (finance) fees(rows, institutionId, cid, ids);

        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> scopeInfo = new LinkedHashMap<>();
        scopeInfo.put("allCampuses", allCampuses);
        scopeInfo.put("scoped", !scope.isEmpty());
        scopeInfo.put("branches", visible.stream().map(b -> Map.of("id", b.get("id"), "name", b.get("name"))).toList());
        scopeInfo.put("selectedBranchId", branchId);
        out.put("scope", scopeInfo);
        out.put("generatedAt", LocalDateTime.now().toString());
        out.put("campuses", new ArrayList<>(rows.values()));
        out.put("totals", totals(rows.values()));
        out.put("attention", attention(actor, institutionId, cid, ids, allCampuses && scope.isEmpty()));
        return out;
    }

    // ------------------------------------------------------------------ blocks

    private void students(Map<Long, Map<String, Object>> rows, long institutionId, long cid, String ids) {
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT branch_id, COUNT(*) FILTER (WHERE status='ADMITTED') AS admitted, COUNT(*) FILTER (WHERE status='APPLIED') AS applicants "
                        + "FROM manacommunity.education_students WHERE institution_id=? AND community_id=? AND branch_id IN (" + ids + ") GROUP BY branch_id", institutionId, cid)) {
            Map<String, Object> target = rows.get(((Number) r.get("branch_id")).longValue());
            if (target != null) target.put("students", Map.of("admitted", num(r.get("admitted")), "applicants", num(r.get("applicants"))));
        }
        rows.values().forEach(t -> t.putIfAbsent("students", Map.of("admitted", 0L, "applicants", 0L)));
    }

    private void attendance(Map<Long, Map<String, Object>> rows, long institutionId, long cid, String ids) {
        Map<Long, Map<String, Object>> marked = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT sec.branch_id, COUNT(*) FILTER (WHERE ar.status='PRESENT') AS present, COUNT(*) FILTER (WHERE ar.status='ABSENT') AS absent, COUNT(*) FILTER (WHERE ar.status='LATE') AS late, "
                        + "COUNT(*) AS marked, COUNT(DISTINCT ar.timetable_entry_id) AS periods_marked FROM manacommunity.education_attendance_records ar "
                        + "JOIN manacommunity.education_sections sec ON sec.id=ar.section_id AND sec.institution_id=ar.institution_id AND sec.community_id=ar.community_id "
                        + "WHERE ar.institution_id=? AND ar.community_id=? AND ar.attendance_date=CURRENT_DATE AND sec.branch_id IN (" + ids + ") GROUP BY sec.branch_id", institutionId, cid)) {
            marked.put(((Number) r.get("branch_id")).longValue(), r);
        }
        Map<Long, Long> scheduled = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT branch_id, COUNT(*) AS periods FROM manacommunity.education_timetable_entries WHERE institution_id=? AND community_id=? AND active=TRUE AND day_of_week=? "
                        + "AND effective_from<=CURRENT_DATE AND (effective_until IS NULL OR effective_until>=CURRENT_DATE) AND branch_id IN (" + ids + ") GROUP BY branch_id",
                institutionId, cid, LocalDate.now().getDayOfWeek().getValue())) {
            scheduled.put(((Number) r.get("branch_id")).longValue(), num(r.get("periods")));
        }
        for (Map.Entry<Long, Map<String, Object>> e : rows.entrySet()) {
            Map<String, Object> m = marked.getOrDefault(e.getKey(), Map.of());
            long present = num(m.get("present")), late = num(m.get("late")), absent = num(m.get("absent")), total = num(m.get("marked"));
            long periods = scheduled.getOrDefault(e.getKey(), 0L), periodsMarked = num(m.get("periods_marked"));
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("present", present);
            a.put("late", late);
            a.put("absent", absent);
            a.put("marked", total);
            a.put("percentPresent", total == 0 ? null : pct(present + late, total));
            a.put("periodsScheduled", periods);
            a.put("periodsMarked", periodsMarked);
            a.put("periodsPending", Math.max(0, periods - periodsMarked));
            e.getValue().put("attendance", a);
        }
    }

    private void staffAttendance(Map<Long, Map<String, Object>> rows, long institutionId, long cid, String ids) {
        Map<Long, Map<String, Object>> byBranch = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT branch_id, COUNT(*) FILTER (WHERE status IN ('PRESENT','LATE','HALF_DAY')) AS present, COUNT(*) FILTER (WHERE status='ABSENT') AS absent, COUNT(*) FILTER (WHERE status='ON_LEAVE') AS on_leave "
                        + "FROM manacommunity.education_staff_attendance WHERE institution_id=? AND community_id=? AND attendance_date=CURRENT_DATE AND branch_id IN (" + ids + ") GROUP BY branch_id", institutionId, cid)) {
            byBranch.put(((Number) r.get("branch_id")).longValue(), r);
        }
        for (Map.Entry<Long, Map<String, Object>> e : rows.entrySet()) {
            Map<String, Object> m = byBranch.getOrDefault(e.getKey(), Map.of());
            e.getValue().put("staffAttendance", Map.of("present", num(m.get("present")), "absent", num(m.get("absent")), "onLeave", num(m.get("on_leave"))));
        }
    }

    private void exams(Map<Long, Map<String, Object>> rows, long institutionId, long cid, String ids) {
        Map<Long, Long> byBranch = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT branch_id, COUNT(*) AS upcoming FROM manacommunity.education_examinations WHERE institution_id=? AND community_id=? AND status='SCHEDULED' "
                        + "AND exam_date BETWEEN CURRENT_DATE AND CURRENT_DATE + 7 AND branch_id IN (" + ids + ") GROUP BY branch_id", institutionId, cid)) {
            byBranch.put(((Number) r.get("branch_id")).longValue(), num(r.get("upcoming")));
        }
        rows.forEach((k, v) -> v.put("examsNext7Days", byBranch.getOrDefault(k, 0L)));
    }

    private void fees(Map<Long, Map<String, Object>> rows, long institutionId, long cid, String ids) {
        Map<Long, Map<String, Object>> byBranch = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT s.branch_id, COALESCE(SUM(fi.net_amount),0) AS billed, COALESCE(SUM(fi.paid_amount),0) AS collected, "
                        + "COALESCE(SUM(CASE WHEN fi.status IN ('ISSUED','PARTIAL') THEN fi.net_amount - fi.paid_amount ELSE 0 END),0) AS outstanding, "
                        + "COUNT(*) FILTER (WHERE fi.status IN ('ISSUED','PARTIAL')) AS open_invoices FROM manacommunity.education_fee_invoices fi "
                        + "JOIN manacommunity.education_students s ON s.id=fi.student_id AND s.institution_id=fi.institution_id AND s.community_id=fi.community_id "
                        + "WHERE fi.institution_id=? AND fi.community_id=? AND fi.status<>'VOID' AND s.branch_id IN (" + ids + ") GROUP BY s.branch_id", institutionId, cid)) {
            byBranch.put(((Number) r.get("branch_id")).longValue(), r);
        }
        for (Map.Entry<Long, Map<String, Object>> e : rows.entrySet()) {
            Map<String, Object> m = byBranch.getOrDefault(e.getKey(), Map.of());
            BigDecimal billed = dec(m.get("billed")), collected = dec(m.get("collected"));
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("billed", billed);
            f.put("collected", collected);
            f.put("outstanding", dec(m.get("outstanding")));
            f.put("openInvoices", num(m.get("open_invoices")));
            f.put("collectionPercent", billed.signum() == 0 ? null : collected.multiply(BigDecimal.valueOf(100)).divide(billed, 1, RoundingMode.HALF_UP));
            e.getValue().put("fees", f);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> totals(Iterable<Map<String, Object>> rows) {
        long admitted = 0, applicants = 0, present = 0, late = 0, absent = 0, marked = 0, pendingPeriods = 0, staffPresent = 0, staffAbsent = 0, exams = 0, openInvoices = 0;
        BigDecimal billed = BigDecimal.ZERO, collected = BigDecimal.ZERO, outstanding = BigDecimal.ZERO;
        boolean hasStudents = false, hasFees = false;
        for (Map<String, Object> r : rows) {
            if (r.get("students") instanceof Map<?, ?> s) {
                hasStudents = true;
                admitted += num(s.get("admitted"));
                applicants += num(s.get("applicants"));
            }
            if (r.get("attendance") instanceof Map<?, ?> a) {
                present += num(a.get("present"));
                late += num(a.get("late"));
                absent += num(a.get("absent"));
                marked += num(a.get("marked"));
                pendingPeriods += num(a.get("periodsPending"));
            }
            if (r.get("staffAttendance") instanceof Map<?, ?> st) {
                staffPresent += num(st.get("present"));
                staffAbsent += num(st.get("absent"));
            }
            exams += num(r.get("examsNext7Days"));
            if (r.get("fees") instanceof Map<?, ?> f) {
                hasFees = true;
                billed = billed.add(dec(f.get("billed")));
                collected = collected.add(dec(f.get("collected")));
                outstanding = outstanding.add(dec(f.get("outstanding")));
                openInvoices += num(f.get("openInvoices"));
            }
        }
        Map<String, Object> t = new LinkedHashMap<>();
        if (hasStudents) {
            t.put("students", Map.of("admitted", admitted, "applicants", applicants));
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("present", present);
            a.put("late", late);
            a.put("absent", absent);
            a.put("marked", marked);
            a.put("percentPresent", marked == 0 ? null : pct(present + late, marked));
            a.put("periodsPending", pendingPeriods);
            t.put("attendance", a);
            t.put("staffAttendance", Map.of("present", staffPresent, "absent", staffAbsent));
            t.put("examsNext7Days", exams);
        }
        if (hasFees) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("billed", billed);
            f.put("collected", collected);
            f.put("outstanding", outstanding);
            f.put("openInvoices", openInvoices);
            f.put("collectionPercent", billed.signum() == 0 ? null : collected.multiply(BigDecimal.valueOf(100)).divide(billed, 1, RoundingMode.HALF_UP));
            t.put("fees", f);
        }
        return t;
    }

    // ------------------------------------------------------------------ things waiting on someone

    private List<Map<String, Object>> attention(UserPrincipal actor, long institutionId, long cid, String ids, boolean institutionWide) {
        List<Map<String, Object>> items = new ArrayList<>();
        String branchStudents = "JOIN manacommunity.education_students s ON s.id=%s.student_id AND s.institution_id=%s.institution_id AND s.community_id=%s.community_id ";
        if (can(actor, institutionId, EducationPermission.ATTENDANCE_APPROVE)) {
            items.add(item("attendanceCorrections", "Attendance corrections awaiting approval", "attendance", count(
                    "SELECT COUNT(*) FROM manacommunity.education_attendance_correction_requests r " + branchStudents.formatted("r", "r", "r") + "WHERE r.institution_id=? AND r.community_id=? AND r.status='PENDING' AND s.branch_id IN (" + ids + ")", institutionId, cid)));
        }
        if (can(actor, institutionId, EducationPermission.DISCIPLINE_MANAGE)) {
            items.add(item("openIncidents", "Open major or critical discipline incidents", "students", count(
                    "SELECT COUNT(*) FROM manacommunity.education_discipline_incidents i " + branchStudents.formatted("i", "i", "i") + "WHERE i.institution_id=? AND i.community_id=? AND i.status<>'CLOSED' AND i.severity IN ('MAJOR','CRITICAL') AND s.branch_id IN (" + ids + ")", institutionId, cid)));
        }
        if (can(actor, institutionId, EducationPermission.ADMISSIONS_MANAGE)) {
            items.add(item("admissionFollowups", "Admission follow-ups overdue", "students", count(
                    "SELECT COUNT(*) FROM manacommunity.education_admission_enquiries WHERE institution_id=? AND community_id=? AND status NOT IN ('ADMITTED','CLOSED') AND follow_up_on < CURRENT_DATE AND branch_id IN (" + ids + ")", institutionId, cid)));
            items.add(item("admissionDocuments", "Applicants with documents still pending", "students", count(
                    "SELECT COUNT(DISTINCT d.enquiry_id) FROM manacommunity.education_admission_documents d JOIN manacommunity.education_admission_enquiries e ON e.id=d.enquiry_id "
                            + "WHERE d.institution_id=? AND d.community_id=? AND d.status IN ('REQUIRED','REJECTED') AND e.status NOT IN ('ADMITTED','CLOSED') AND e.branch_id IN (" + ids + ")", institutionId, cid)));
        }
        if (can(actor, institutionId, EducationPermission.LIBRARY_MANAGE)) {
            items.add(item("libraryOverdue", "Library books overdue", "campus", count(
                    "SELECT COUNT(*) FROM manacommunity.education_library_loans l " + branchStudents.formatted("l", "l", "l") + "WHERE l.institution_id=? AND l.community_id=? AND l.status='ISSUED' AND l.due_on<CURRENT_DATE AND s.branch_id IN (" + ids + ")", institutionId, cid)));
        }
        if (can(actor, institutionId, EducationPermission.HOSTEL_MANAGE)) {
            items.add(item("hostelLeaves", "Hostel out-passes awaiting review", "campus", count(
                    "SELECT COUNT(*) FROM manacommunity.education_hostel_leaves l JOIN manacommunity.education_hostel_allocations a ON a.id=l.allocation_id JOIN manacommunity.education_hostel_rooms r ON r.id=a.room_id "
                            + "WHERE l.institution_id=? AND l.community_id=? AND l.status='PENDING' AND r.branch_id IN (" + ids + ")", institutionId, cid)));
        }
        if (can(actor, institutionId, EducationPermission.TRANSPORT_MANAGE)) {
            items.add(item("transportDue", "Vehicle maintenance due within 14 days", "campus", count(
                    "SELECT COUNT(*) FROM (SELECT DISTINCT ON (m.vehicle_id, m.kind) rt.branch_id, m.next_due_date FROM manacommunity.education_transport_maintenance m "
                            + "JOIN manacommunity.education_transport_vehicles v ON v.id=m.vehicle_id JOIN manacommunity.education_transport_routes rt ON rt.id=v.route_id "
                            + "WHERE m.institution_id=? AND m.community_id=? AND v.active=TRUE ORDER BY m.vehicle_id, m.kind, m.service_date DESC, m.id DESC) x "
                            + "WHERE next_due_date IS NOT NULL AND next_due_date <= CURRENT_DATE + 14 AND branch_id IN (" + ids + ")", institutionId, cid)));
        }
        if (can(actor, institutionId, EducationPermission.ASSETS_MANAGE)) {
            items.add(item("assetMaintenance", "Asset maintenance due within 14 days", "campus", count(
                    "SELECT COUNT(*) FROM manacommunity.education_asset_maintenance m JOIN manacommunity.education_assets a ON a.id=m.asset_id "
                            + "WHERE m.institution_id=? AND m.community_id=? AND m.status='SCHEDULED' AND m.scheduled_on <= CURRENT_DATE + 14 AND (a.branch_id IN (" + ids + ")" + (institutionWide ? " OR a.branch_id IS NULL" : "") + ")", institutionId, cid)));
        }
        if (institutionWide) {
            if (can(actor, institutionId, EducationPermission.PROCUREMENT_APPROVE)) {
                items.add(item("purchaseApprovals", "Purchase requests awaiting approval", "campus", count(
                        "SELECT COUNT(*) FROM manacommunity.education_purchase_requests WHERE institution_id=? AND community_id=? AND status='SUBMITTED'", institutionId, cid)));
            }
            if (can(actor, institutionId, EducationPermission.COMPLAINTS_MANAGE)) {
                items.add(item("complaintsOverdue", "Complaints past their response time", "family", count(
                        "SELECT COUNT(*) FROM manacommunity.education_support_tickets WHERE institution_id=? AND community_id=? AND status IN ('OPEN','IN_PROGRESS') AND due_at < NOW()", institutionId, cid)));
            }
            if (can(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE)) {
                items.add(item("documentsToSign", "Documents waiting for a signature", "students", count(
                        "SELECT COUNT(*) FROM manacommunity.education_generated_documents WHERE institution_id=? AND community_id=? AND status='PENDING_SIGNATURE'", institutionId, cid)));
                items.add(item("documentsExpiring", "Documents expiring within 30 days", "students", count(
                        "SELECT (SELECT COUNT(*) FROM manacommunity.education_generated_documents WHERE institution_id=? AND community_id=? AND status='ISSUED' AND expires_on IS NOT NULL AND expires_on <= CURRENT_DATE + 30) "
                                + "+ (SELECT COUNT(*) FROM manacommunity.education_student_documents WHERE institution_id=? AND community_id=? AND expires_on IS NOT NULL AND expires_on <= CURRENT_DATE + 30)", institutionId, cid, institutionId, cid)));
            }
        }
        return items;
    }

    private boolean can(UserPrincipal actor, long institutionId, EducationPermission p) {
        return access.has(actor, institutionId, p);
    }

    private long count(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    private static Map<String, Object> item(String key, String label, String tab, long count) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        m.put("tab", tab);
        m.put("count", count);
        return m;
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }

    private static BigDecimal dec(Object o) {
        return o instanceof BigDecimal b ? b : o instanceof Number n ? BigDecimal.valueOf(n.doubleValue()) : BigDecimal.ZERO;
    }

    private static BigDecimal pct(long part, long whole) {
        return BigDecimal.valueOf(part * 100.0 / whole).setScale(1, RoundingMode.HALF_UP);
    }

}
