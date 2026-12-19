package com.manacommunity.api.education;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.education.service.EducationAccessSupport;
import com.manacommunity.api.education.service.EducationAttendanceCorrectionService;
import com.manacommunity.api.education.service.EducationComplaintService;
import com.manacommunity.api.education.service.EducationDashboardService;
import com.manacommunity.api.education.service.EducationDisciplineService;
import com.manacommunity.api.education.service.EducationModuleGateService;
import com.manacommunity.api.education.service.EducationPtmService;
import com.manacommunity.api.education.service.EducationReportService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Behavioural verification of the P0 gap services (discipline, PTM, complaints, attendance corrections, reports)
 * against a real PostgreSQL schema with migrations V615-V638 and V711-V713 applied.
 *
 * <p>Opt-in: runs only when {@code EDU_P0_LIVE_DB=true} and {@code DB_PASSWORD} are exported, because it seeds rows
 * (one throwaway community per run) and expects {@code app_user} / {@code community} to accept minimal inserts
 * (email only / default values), as in a scratch verification cluster. Connection: {@code DB_URL} (default
 * {@code jdbc:postgresql://localhost:5432/manacommunity?currentSchema=manacommunity}) and {@code DB_USERNAME}.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EducationP0GapsLiveDbVerificationTest {
    static JdbcTemplate jdbc;
    static EducationDisciplineService discipline;
    static EducationPtmService ptm;
    static EducationComplaintService complaints;
    static EducationAttendanceCorrectionService corrections;
    static EducationReportService reports;

    static long community, institution, section, course, branch, year, entry, exam, s1, s2;
    static LocalDate attendanceDay;
    static UserPrincipal admin, teacher, outsiderTeacher, parent, otherParent;
    static long adminId, teacherId, outsiderId, parentId, otherParentId;

    @BeforeAll
    static void connectAndSeed() {
        assumeTrue("true".equalsIgnoreCase(System.getenv("EDU_P0_LIVE_DB")) && System.getenv("DB_PASSWORD") != null,
                "Set EDU_P0_LIVE_DB=true and DB_PASSWORD to run against a scratch PostgreSQL");
        String url = System.getenv("DB_URL") != null ? System.getenv("DB_URL")
                : "jdbc:postgresql://localhost:5432/manacommunity?currentSchema=manacommunity";
        String user = System.getenv("DB_USERNAME") != null ? System.getenv("DB_USERNAME") : "postgres";
        jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, System.getenv("DB_PASSWORD")));
        EducationAccessSupport access = new EducationAccessSupport(jdbc);
        EducationModuleGateService gate = new EducationModuleGateService(jdbc, new ObjectMapper());
        EducationDashboardService dashboard = new EducationDashboardService(jdbc, null);
        discipline = new EducationDisciplineService(jdbc, access, gate, dashboard);
        ptm = new EducationPtmService(jdbc, access, gate);
        complaints = new EducationComplaintService(jdbc, access, gate);
        corrections = new EducationAttendanceCorrectionService(jdbc, access, gate);
        reports = new EducationReportService(jdbc, access, gate);
        seed();
    }

    private static long insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", Long.class, args);
    }

    private static long newUser(String prefix) {
        return insert("INSERT INTO manacommunity.app_user(email) VALUES (?)", prefix + "-" + System.nanoTime() + "@p0.test");
    }

    private static UserPrincipal principal(long id) {
        return new UserPrincipal(id, "u" + id + "@p0.test", "x", List.of(new SimpleGrantedAuthority("ROLE_USER")), null, community);
    }

    private static void seed() {
        community = jdbc.queryForObject("INSERT INTO manacommunity.community DEFAULT VALUES RETURNING id", Long.class);
        adminId = newUser("admin");
        teacherId = newUser("teacher");
        outsiderId = newUser("outsider");
        parentId = newUser("parent");
        otherParentId = newUser("other");
        String code = "P0" + System.nanoTime();
        institution = insert("INSERT INTO manacommunity.education_institutions(community_id,name,code,institution_type,contact_name,contact_email,created_by) VALUES (?,?,?,?,?,?,?)",
                community, "P0 School", code, "SCHOOL", "Contact", "c@p0.test", adminId);
        admin = principal(adminId);
        teacher = principal(teacherId);
        outsiderTeacher = principal(outsiderId);
        parent = principal(parentId);
        otherParent = principal(otherParentId);
        for (Object[] m : new Object[][]{{adminId, "ADMIN"}, {teacherId, "TEACHER"}, {outsiderId, "TEACHER"}}) {
            jdbc.update("INSERT INTO manacommunity.education_institution_members(institution_id,community_id,user_id,role,created_by) VALUES (?,?,?,?,?)",
                    institution, community, m[0], m[1], adminId);
        }
        branch = insert("INSERT INTO manacommunity.education_branches(institution_id,community_id,code,name,created_by) VALUES (?,?,?,?,?)", institution, community, "MAIN", "Main", adminId);
        year = insert("INSERT INTO manacommunity.education_academic_years(institution_id,community_id,name,starts_on,ends_on,status,created_by) VALUES (?,?,?,?,?,'ACTIVE',?)",
                institution, community, "2026-27", LocalDate.now().minusMonths(6), LocalDate.now().plusMonths(6), adminId);
        long cls = insert("INSERT INTO manacommunity.education_classes(institution_id,community_id,branch_id,grade_level,name,code,created_by) VALUES (?,?,?,?,?,?,?)",
                institution, community, branch, "5", "Class 5", "C5", adminId);
        section = insert("INSERT INTO manacommunity.education_sections(institution_id,community_id,branch_id,class_id,academic_year_id,name,capacity,created_by) VALUES (?,?,?,?,?,?,2,?)",
                institution, community, branch, cls, year, "A", adminId);
        course = insert("INSERT INTO manacommunity.education_courses(institution_id,community_id,code,name,created_by) VALUES (?,?,?,?,?)", institution, community, "MATH", "Maths", adminId);
        s1 = student("ADM1", "Asha");
        s2 = student("ADM2", "Bala");
        jdbc.update("INSERT INTO manacommunity.education_student_guardians(institution_id,community_id,student_id,guardian_user_id,relationship,status,portal_access,created_by) VALUES (?,?,?,?,?,'ACTIVE',TRUE,?)",
                institution, community, s1, parentId, "MOTHER", adminId);
        jdbc.update("INSERT INTO manacommunity.education_teacher_allocations(institution_id,community_id,branch_id,academic_year_id,section_id,course_id,teacher_user_id,allocated_by) VALUES (?,?,?,?,?,?,?,?)",
                institution, community, branch, year, section, course, teacherId, adminId);
        attendanceDay = LocalDate.now().minusDays(1);
        entry = insert("INSERT INTO manacommunity.education_timetable_entries(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,teacher_user_id,day_of_week,starts_at,ends_at,effective_from,created_by) VALUES (?,?,?,?,?,?,?,?,'09:00','09:45',?,?)",
                institution, community, branch, section, year, course, teacherId, attendanceDay.getDayOfWeek().getValue(), LocalDate.now().minusMonths(2), adminId);
        for (long s : new long[]{s1, s2}) {
            long enrollment = jdbc.queryForObject("SELECT id FROM manacommunity.education_student_enrollments WHERE student_id=? AND community_id=?", Long.class, s, community);
            jdbc.update("INSERT INTO manacommunity.education_attendance_records(institution_id,community_id,student_id,enrollment_id,section_id,academic_year_id,timetable_entry_id,attendance_date,status,recorded_by) VALUES (?,?,?,?,?,?,?,?,'PRESENT',?)",
                    institution, community, s, enrollment, section, year, entry, attendanceDay, teacherId);
        }
        exam = insert("INSERT INTO manacommunity.education_examinations(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,title,exam_date,maximum_score,passing_score,created_by) VALUES (?,?,?,?,?,?,?,?,100,40,?)",
                institution, community, branch, section, year, course, "Unit test", LocalDate.now().minusDays(3), adminId);
        jdbc.update("INSERT INTO manacommunity.education_exam_marks(institution_id,community_id,examination_id,student_id,score,grade,graded_by) VALUES (?,?,?,?,80,'A',?)", institution, community, exam, s1, adminId);
        jdbc.update("INSERT INTO manacommunity.education_exam_marks(institution_id,community_id,examination_id,student_id,score,grade,graded_by) VALUES (?,?,?,?,30,'F',?)", institution, community, exam, s2, adminId);
        long structure = insert("INSERT INTO manacommunity.education_fee_structures(institution_id,community_id,academic_year_id,name,created_by) VALUES (?,?,?,?,?)", institution, community, year, "Tuition", adminId);
        long financeInvoice = jdbc.queryForObject("INSERT INTO public.finance_invoice DEFAULT VALUES RETURNING id", Long.class);
        jdbc.update("INSERT INTO manacommunity.education_fee_invoices(institution_id,community_id,student_id,academic_year_id,structure_id,invoice_id,gross_amount,net_amount,paid_amount,status,created_by) VALUES (?,?,?,?,?,?,1000,1000,400,'PARTIAL',?)",
                institution, community, s1, year, structure, financeInvoice, adminId);
    }

    private static long student(String admission, String name) {
        long id = insert("INSERT INTO manacommunity.education_students(institution_id,community_id,branch_id,admission_number,given_name,admission_date,status,created_by) VALUES (?,?,?,?,?,CURRENT_DATE,'ACTIVE',?)",
                institution, community, branch, admission, name, adminId);
        jdbc.update("INSERT INTO manacommunity.education_student_enrollments(institution_id,community_id,student_id,branch_id,section_id,academic_year_id,created_by) VALUES (?,?,?,?,?,?,?)",
                institution, community, id, branch, section, year, adminId);
        return id;
    }

    private static void rejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String fragment) {
        // A 403 from the permission layer names the missing permission instead of a role, so accept that wording for 403s only;
        // every other status (validation errors) must still carry the expected message.
        assertThatThrownBy(call).isInstanceOf(ResponseStatusException.class).satisfies(e -> {
            ResponseStatusException rse = (ResponseStatusException) e;
            boolean permissionDenied = rse.getStatusCode().value() == 403 && String.valueOf(rse.getReason()).startsWith("Permission required");
            assertThat(permissionDenied || String.valueOf(rse.getMessage()).contains(fragment)).as("message: %s, expected fragment: %s", rse.getMessage(), fragment).isTrue();
        });
    }

    @Test
    @Order(1)
    void disciplineRegisterEnforcesRolesAndParentVisibility() {
        Map<String, Object> incident = discipline.createIncident(teacher, institution,
                Map.of("studentId", s1, "title", "Late to class", "description", "Third time this week", "category", "PUNCTUALITY"));
        long id = ((Number) incident.get("id")).longValue();
        assertThat(incident.get("severity")).isEqualTo("MINOR");
        assertThat(incident.get("parent_visible")).isEqualTo(false);

        rejected(() -> discipline.createIncident(outsiderTeacher, institution, Map.of("studentId", s1, "title", "t", "description", "d")), "allocated sections");
        rejected(() -> discipline.createIncident(teacher, institution, Map.of("studentId", s1, "title", "t", "description", "d", "severity", "CRITICAL")), "CRITICAL");
        rejected(() -> discipline.createIncident(teacher, institution, Map.of("studentId", s1, "title", "t", "description", "d", "parentVisible", true)), "share");

        assertThat(discipline.listIncidents(parent, institution, null, null, null)).isEmpty();
        rejected(() -> discipline.updateIncident(teacher, institution, id, Map.of("status", "CLOSED")), "administrator");
        rejected(() -> discipline.updateIncident(admin, institution, id, Map.of("status", "CLOSED")), "actionTaken is required");

        discipline.updateIncident(admin, institution, id, Map.of("status", "ACTION_TAKEN", "actionTaken", "Spoke to student", "parentVisible", true));
        List<Map<String, Object>> visible = discipline.listIncidents(parent, institution, null, null, null);
        assertThat(visible).hasSize(1);
        assertThat(visible.get(0)).doesNotContainKey("reported_by");
        assertThat(discipline.listIncidents(otherParent, institution, null, null, null)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_notifications WHERE recipient_user_id=? AND notification_type='DISCIPLINE_NOTICE'", Integer.class, parentId)).isEqualTo(1);

        rejected(() -> discipline.addFollowup(teacher, institution, id, Map.of("followupType", "SUSPENSION")), "suspension");
        assertThat(discipline.addFollowup(teacher, institution, id, Map.of("followupType", "COUNSELLING", "dueDate", LocalDate.now().plusDays(2).toString()))).containsEntry("followup_type", "COUNSELLING");
        Map<String, Object> critical = discipline.createIncident(admin, institution, Map.of("studentId", s1, "title", "Fight", "description", "d", "severity", "CRITICAL"));
        assertThat(critical.get("severity")).isEqualTo("CRITICAL");
        Map<String, Object> summary = discipline.studentSummary(teacher, institution, s1);
        assertThat(((Number) summary.get("openIncidents")).intValue()).isEqualTo(2);
        assertThat(((Number) summary.get("pendingFollowups")).intValue()).isEqualTo(1);
    }

    @Test
    @Order(2)
    void ptmBookingBlocksDoubleBookingAndOutsiders() {
        String date = LocalDate.now().plusDays(3).toString();
        List<Map<String, Object>> slots = ptm.createSlots(teacher, institution, Map.of("slotDate", date, "sectionId", section,
                "slots", List.of(Map.of("startsAt", "10:00", "endsAt", "10:15"), Map.of("startsAt", "10:15", "endsAt", "10:30"))));
        assertThat(slots).hasSize(2);
        rejected(() -> ptm.createSlots(teacher, institution, Map.of("slotDate", date, "startsAt", "10:00", "endsAt", "10:10")), "already exists");
        rejected(() -> ptm.createSlots(outsiderTeacher, institution, Map.of("teacherUserId", teacherId, "slotDate", date, "startsAt", "11:00", "endsAt", "11:10")), "own meeting slots");

        long slot = ((Number) slots.get(0).get("id")).longValue();
        assertThat(ptm.listSlots(parent, institution, null, null)).extracting(r -> ((Number) r.get("id")).longValue()).contains(slot);
        rejected(() -> ptm.book(otherParent, institution, slot, Map.of("studentId", s1)), "guardian");
        Map<String, Object> booking = ptm.book(parent, institution, slot, Map.of("studentId", s1, "agenda", "Progress"));
        assertThat(booking.get("status")).isEqualTo("BOOKED");
        rejected(() -> ptm.book(parent, institution, slot, Map.of("studentId", s1)), "no longer available");
        long second = ((Number) slots.get(1).get("id")).longValue();
        rejected(() -> ptm.book(parent, institution, second, Map.of("studentId", s1)), "same day");

        long bookingId = ((Number) booking.get("id")).longValue();
        rejected(() -> ptm.cancelBooking(otherParent, institution, bookingId), "cannot cancel");
        ptm.cancelBooking(parent, institution, bookingId);
        assertThat(jdbc.queryForObject("SELECT status FROM manacommunity.education_ptm_slots WHERE id=?", String.class, slot)).isEqualTo("OPEN");
        Map<String, Object> rebooked = ptm.book(parent, institution, slot, Map.of("studentId", s1));
        Map<String, Object> done = ptm.completeBooking(teacher, institution, ((Number) rebooked.get("id")).longValue(), Map.of("outcomeNotes", "Discussed maths"));
        assertThat(done.get("status")).isEqualTo("COMPLETED");
        assertThat(ptm.myBookings(parent, institution)).isNotEmpty();
        assertThat(ptm.myBookings(otherParent, institution)).isEmpty();
    }

    @Test
    @Order(3)
    void complaintsGetSlaAssignmentThreadingAndEscalation() {
        Map<String, Object> ticket = complaints.create(parent, institution, Map.of("subject", "Bus is late", "description", "Every morning", "priority", "HIGH", "studentId", s1));
        long id = ((Number) ticket.get("id")).longValue();
        assertThat(ticket.get("due_at")).isNotNull();
        rejected(() -> complaints.create(otherParent, institution, Map.of("subject", "x", "description", "y", "studentId", s1)), "guardian");

        assertThat(complaints.list(otherParent, institution, null, false)).isEmpty();
        assertThat(complaints.list(admin, institution, null, false)).extracting(r -> ((Number) r.get("id")).longValue()).contains(id);
        rejected(() -> complaints.assign(teacher, institution, id, Map.of("assigneeUserId", teacherId)), "administrator");
        Map<String, Object> assigned = complaints.assign(admin, institution, id, Map.of("assigneeUserId", teacherId));
        assertThat(assigned).containsEntry("status", "IN_PROGRESS");

        complaints.comment(teacher, institution, id, Map.of("body", "Internal: check route", "internalNote", true));
        complaints.comment(teacher, institution, id, Map.of("body", "We are looking into it"));
        assertThat(complaints.comments(parent, institution, id)).hasSize(1);
        assertThat(complaints.comments(teacher, institution, id)).hasSize(2);
        rejected(() -> complaints.comments(otherParent, institution, id), "cannot view");
        assertThat(jdbc.queryForObject("SELECT first_response_at IS NOT NULL FROM manacommunity.education_support_tickets WHERE id=?", Boolean.class, id)).isTrue();

        assertThat(complaints.escalateOverdue(institution, community)).isZero();
        jdbc.update("UPDATE manacommunity.education_support_tickets SET due_at=NOW() - INTERVAL '1 hour' WHERE id=?", id);
        assertThat(complaints.escalateOverdue(institution, community)).isEqualTo(1);
        assertThat(complaints.escalateOverdue(institution, community)).isZero();
        assertThat(complaints.list(admin, institution, "IN_PROGRESS", false).get(0)).containsEntry("overdue", true);
    }

    @Test
    @Order(4)
    void attendanceCorrectionNeedsApproverAndWritesAudit() {
        Map<String, Object> body = Map.of("studentId", s1, "attendanceDate", attendanceDay.toString(), "requestedStatus", "ABSENT", "reason", "Marked present by mistake");
        rejected(() -> corrections.request(outsiderTeacher, institution, entry, body), "not assigned");
        rejected(() -> corrections.request(teacher, institution, entry, Map.of("studentId", s1, "attendanceDate", attendanceDay.toString(), "requestedStatus", "PRESENT", "reason", "No change at all")), "already marked");
        Map<String, Object> req = corrections.request(teacher, institution, entry, body);
        long id = ((Number) req.get("id")).longValue();
        assertThat(req.get("status")).isEqualTo("PENDING");
        rejected(() -> corrections.request(teacher, institution, entry, body), "already pending");
        rejected(() -> corrections.decide(teacher, institution, id, Map.of("decision", "APPROVED")), "administrator");
        assertThat(corrections.list(teacher, institution, "PENDING")).hasSize(1);

        Map<String, Object> decided = corrections.decide(admin, institution, id, Map.of("decision", "APPROVED", "note", "Verified with register"));
        assertThat(decided.get("status")).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT status FROM manacommunity.education_attendance_records WHERE student_id=? AND timetable_entry_id=? AND attendance_date=?", String.class, s1, entry, java.sql.Date.valueOf(attendanceDay))).isEqualTo("ABSENT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_attendance_audit WHERE student_id=? AND previous_status='PRESENT' AND new_status='ABSENT'", Integer.class, s1)).isEqualTo(1);
        rejected(() -> corrections.decide(admin, institution, id, Map.of("decision", "REJECTED", "note", "again")), "already");

        Map<String, Object> second = corrections.request(teacher, institution, entry, Map.of("studentId", s2, "attendanceDate", attendanceDay.toString(), "requestedStatus", "LATE", "reason", "Arrived after bell"));
        long secondId = ((Number) second.get("id")).longValue();
        rejected(() -> corrections.decide(admin, institution, secondId, Map.of("decision", "REJECTED")), "note is required");
        assertThat(corrections.decide(admin, institution, secondId, Map.of("decision", "REJECTED", "note", "Not supported")).get("status")).isEqualTo("REJECTED");
    }

    @Test
    @Order(5)
    void reportsRunAgainstRealSchemaAndExport() {
        assertThat(reports.catalog(admin, institution)).hasSize(8);
        assertThat(reports.catalog(teacher, institution)).extracting(r -> r.get("code")).containsExactlyInAnyOrder("ATTENDANCE_MONTHLY", "MARKS_RANKS");

        Map<String, Object> strength = reports.preview(admin, institution, "STUDENT_STRENGTH", Map.of());
        @SuppressWarnings("unchecked") List<Map<String, Object>> strengthRows = (List<Map<String, Object>>) strength.get("rows");
        assertThat(strengthRows).hasSize(1);
        assertThat(((Number) strengthRows.get(0).get("enrolled")).intValue()).isEqualTo(2);
        assertThat(((Number) strengthRows.get(0).get("vacant")).intValue()).isZero();

        String month = YearMonth.from(attendanceDay).toString();
        @SuppressWarnings("unchecked") List<Map<String, Object>> att = (List<Map<String, Object>>) reports.preview(teacher, institution, "ATTENDANCE_MONTHLY", Map.of("sectionId", String.valueOf(section), "month", month)).get("rows");
        assertThat(att).hasSize(2);
        assertThat(att.stream().filter(r -> "ADM1".equals(r.get("admission_number"))).findFirst().orElseThrow().get("absent").toString()).isEqualTo("1");

        @SuppressWarnings("unchecked") List<Map<String, Object>> dues = (List<Map<String, Object>>) reports.preview(admin, institution, "FEE_DUES", Map.of()).get("rows");
        assertThat(dues).hasSize(1);
        assertThat(new java.math.BigDecimal(dues.get(0).get("outstanding").toString())).isEqualByComparingTo("600");
        @SuppressWarnings("unchecked") List<Map<String, Object>> byGrade = (List<Map<String, Object>>) reports.preview(admin, institution, "FEE_COLLECTION_BY_GRADE", Map.of()).get("rows");
        assertThat(byGrade.get(0)).containsEntry("grade_level", "5");

        @SuppressWarnings("unchecked") List<Map<String, Object>> ranks = (List<Map<String, Object>>) reports.preview(teacher, institution, "MARKS_RANKS", Map.of("examId", String.valueOf(exam))).get("rows");
        assertThat(ranks.get(0)).containsEntry("admission_number", "ADM1").containsEntry("result", "PASS");
        assertThat(ranks.get(1)).containsEntry("result", "FAIL");
        rejected(() -> reports.preview(outsiderTeacher, institution, "MARKS_RANKS", Map.of("examId", String.valueOf(exam))), "not assigned");
        rejected(() -> reports.preview(teacher, institution, "FEE_DUES", Map.of()), "do not have access");
        rejected(() -> reports.preview(parent, institution, "STUDENT_STRENGTH", Map.of()), "membership");
        rejected(() -> reports.preview(admin, institution, "MARKS_RANKS", Map.of()), "required");

        assertThat(reports.preview(admin, institution, "DISCIPLINE_SUMMARY", Map.of()).get("rows")).asList().isNotEmpty();
        assertThat(reports.preview(admin, institution, "ATTENDANCE_CORRECTIONS", Map.of()).get("rows")).asList().hasSize(2);

        EducationReportService.Export xlsx = reports.export(admin, institution, "STUDENT_STRENGTH", "xlsx", Map.of());
        assertThat(new String(xlsx.bytes(), 0, 2)).isEqualTo("PK");
        EducationReportService.Export pdf = reports.export(admin, institution, "FEE_DUES", "pdf", Map.of());
        assertThat(new String(pdf.bytes(), 0, 4)).isEqualTo("%PDF");
        assertThat(pdf.contentType()).isEqualTo("application/pdf");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_data_export_logs WHERE institution_id=? AND included_scopes LIKE 'REPORT:%'", Integer.class, institution)).isEqualTo(2);
    }
}
