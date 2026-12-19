package com.manacommunity.api.education;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.education.security.EducationPermissionService;
import com.manacommunity.api.education.service.EducationAccessSupport;
import com.manacommunity.api.education.service.EducationAttendanceCorrectionService;
import com.manacommunity.api.education.service.EducationCampusDashboardService;
import com.manacommunity.api.education.service.EducationCareerService;
import com.manacommunity.api.education.service.EducationDashboardService;
import com.manacommunity.api.education.service.EducationDisciplineService;
import com.manacommunity.api.education.service.EducationHealthService;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Behavioural verification of the P3 work (role catalogue and permission matrix, several roles per member, campus scope, class teachers,
 * and the campus dashboard) against a real PostgreSQL schema with migrations V615-V638 and V711-V720 applied.
 * Opt-in like the P0 to P2 tests: {@code EDU_P0_LIVE_DB=true} and {@code DB_PASSWORD}, on a scratch database.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EducationP3GapsLiveDbVerificationTest {
    static JdbcTemplate jdbc;
    static EducationPermissionService permissions;
    static EducationAccessSupport access;
    static EducationCampusDashboardService dashboard;
    static EducationDisciplineService discipline;
    static EducationPtmService ptm;
    static EducationAttendanceCorrectionService corrections;
    static EducationHealthService health;
    static EducationReportService reports;

    static long community, institution, year, course, mainBranch, northBranch, mainSection, northSection, entryMain, s1, s2, s3;
    static long adminId, secondAdminId, teacherId, classTeacherId, nurseId, accountantId, coordinatorId, counsellorId, parentId, outsiderId;
    static UserPrincipal admin, secondAdmin, teacher, classTeacher, nurse, accountant, coordinator, counsellor, parent, outsider;

    @BeforeAll
    static void connectAndSeed() {
        assumeTrue("true".equalsIgnoreCase(System.getenv("EDU_P0_LIVE_DB")) && System.getenv("DB_PASSWORD") != null,
                "Set EDU_P0_LIVE_DB=true and DB_PASSWORD to run against a scratch PostgreSQL");
        String url = System.getenv("DB_URL") != null ? System.getenv("DB_URL") : "jdbc:postgresql://localhost:5432/manacommunity?currentSchema=manacommunity";
        String user = System.getenv("DB_USERNAME") != null ? System.getenv("DB_USERNAME") : "postgres";
        jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, System.getenv("DB_PASSWORD")));
        permissions = new EducationPermissionService(jdbc);
        access = new EducationAccessSupport(jdbc, permissions);
        EducationModuleGateService gate = new EducationModuleGateService(jdbc, new ObjectMapper());
        EducationDashboardService notifier = new EducationDashboardService(jdbc, null);
        dashboard = new EducationCampusDashboardService(jdbc, access, gate);
        discipline = new EducationDisciplineService(jdbc, access, gate, notifier);
        ptm = new EducationPtmService(jdbc, access, gate);
        corrections = new EducationAttendanceCorrectionService(jdbc, access, gate);
        health = new EducationHealthService(jdbc, access, gate, notifier);
        reports = new EducationReportService(jdbc, access, gate);
        seed();
    }

    private static long insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", Long.class, args);
    }

    private static long newUser(String prefix) {
        return insert("INSERT INTO manacommunity.app_user(email, full_name, phone) VALUES (?,?,?)", prefix + "-" + System.nanoTime() + "@p3.test", "Person " + prefix, "9000000000");
    }

    private static UserPrincipal principal(long id) {
        return new UserPrincipal(id, "u" + id + "@p3.test", "x", List.of(new SimpleGrantedAuthority("ROLE_USER")), null, community);
    }

    private static void member(long userId, String role) {
        jdbc.update("INSERT INTO manacommunity.education_institution_members(institution_id,community_id,user_id,role,created_by) VALUES (?,?,?,?,?)", institution, community, userId, role, adminId);
    }

    private static long student(String admission, long branch, long section) {
        long id = insert("INSERT INTO manacommunity.education_students(institution_id,community_id,branch_id,admission_number,given_name,admission_date,status,created_by) VALUES (?,?,?,?,?,CURRENT_DATE,'ADMITTED',?)",
                institution, community, branch, admission, "Stu" + admission, adminId);
        jdbc.update("INSERT INTO manacommunity.education_student_enrollments(institution_id,community_id,student_id,branch_id,section_id,academic_year_id,created_by) VALUES (?,?,?,?,?,?,?)", institution, community, id, branch, section, year, adminId);
        return id;
    }

    private static void seed() {
        community = jdbc.queryForObject("INSERT INTO manacommunity.community DEFAULT VALUES RETURNING id", Long.class);
        adminId = newUser("admin");
        secondAdminId = newUser("admin2");
        teacherId = newUser("teacher");
        classTeacherId = newUser("classteacher");
        nurseId = newUser("nurse");
        accountantId = newUser("accountant");
        coordinatorId = newUser("coordinator");
        counsellorId = newUser("counsellor");
        parentId = newUser("parent");
        outsiderId = newUser("outsider");
        institution = insert("INSERT INTO manacommunity.education_institutions(community_id,name,code,institution_type,contact_name,contact_email,created_by) VALUES (?,?,?,?,?,?,?)",
                community, "P3 School", "P3" + System.nanoTime(), "SCHOOL", "Contact", "c@p3.test", adminId);
        jdbc.update("UPDATE manacommunity.education_institutions SET status='VERIFIED' WHERE id=?", institution);
        member(adminId, "ADMIN");
        member(secondAdminId, "TEACHER");
        member(teacherId, "TEACHER");
        member(classTeacherId, "TEACHER");
        member(nurseId, "STAFF");
        member(accountantId, "STAFF");
        member(coordinatorId, "TEACHER");
        member(counsellorId, "STAFF");
        admin = principal(adminId);
        secondAdmin = principal(secondAdminId);
        teacher = principal(teacherId);
        classTeacher = principal(classTeacherId);
        nurse = principal(nurseId);
        accountant = principal(accountantId);
        coordinator = principal(coordinatorId);
        counsellor = principal(counsellorId);
        parent = principal(parentId);
        outsider = principal(outsiderId);
        mainBranch = insert("INSERT INTO manacommunity.education_branches(institution_id,community_id,code,name,created_by) VALUES (?,?,?,?,?)", institution, community, "MAIN", "Main Campus", adminId);
        northBranch = insert("INSERT INTO manacommunity.education_branches(institution_id,community_id,code,name,created_by) VALUES (?,?,?,?,?)", institution, community, "NORTH", "North Campus", adminId);
        year = insert("INSERT INTO manacommunity.education_academic_years(institution_id,community_id,name,starts_on,ends_on,status,created_by) VALUES (?,?,?,?,?,'ACTIVE',?)", institution, community, "2026-27", LocalDate.now().minusMonths(6), LocalDate.now().plusMonths(6), adminId);
        course = insert("INSERT INTO manacommunity.education_courses(institution_id,community_id,code,name,created_by) VALUES (?,?,?,?,?)", institution, community, "MATH", "Maths", adminId);
        long mainClass = insert("INSERT INTO manacommunity.education_classes(institution_id,community_id,branch_id,grade_level,name,code,created_by) VALUES (?,?,?,?,?,?,?)", institution, community, mainBranch, "5", "Class 5", "M5", adminId);
        long northClass = insert("INSERT INTO manacommunity.education_classes(institution_id,community_id,branch_id,grade_level,name,code,created_by) VALUES (?,?,?,?,?,?,?)", institution, community, northBranch, "5", "Class 5", "N5", adminId);
        mainSection = insert("INSERT INTO manacommunity.education_sections(institution_id,community_id,branch_id,class_id,academic_year_id,name,capacity,created_by) VALUES (?,?,?,?,?,?,40,?)", institution, community, mainBranch, mainClass, year, "A", adminId);
        northSection = insert("INSERT INTO manacommunity.education_sections(institution_id,community_id,branch_id,class_id,academic_year_id,name,capacity,created_by) VALUES (?,?,?,?,?,?,40,?)", institution, community, northBranch, northClass, year, "A", adminId);
        s1 = student("P3A", mainBranch, mainSection);
        s2 = student("P3B", northBranch, northSection);
        s3 = student("P3C", mainBranch, mainSection);
        jdbc.update("INSERT INTO manacommunity.education_student_guardians(institution_id,community_id,student_id,guardian_user_id,relationship,status,portal_access,created_by) VALUES (?,?,?,?,?,'ACTIVE',TRUE,?)", institution, community, s1, parentId, "MOTHER", adminId);
        jdbc.update("INSERT INTO manacommunity.education_teacher_allocations(institution_id,community_id,branch_id,academic_year_id,section_id,course_id,teacher_user_id,allocated_by) VALUES (?,?,?,?,?,?,?,?)", institution, community, mainBranch, year, mainSection, course, teacherId, adminId);
        // a timetable period today in each campus, with attendance marked for the main campus only
        int today = LocalDate.now().getDayOfWeek().getValue();
        entryMain = insert("INSERT INTO manacommunity.education_timetable_entries(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,teacher_user_id,day_of_week,starts_at,ends_at,effective_from,created_by) VALUES (?,?,?,?,?,?,?,?,'09:00','09:45',?,?)",
                institution, community, mainBranch, mainSection, year, course, teacherId, today, LocalDate.now().minusMonths(1), adminId);
        insert("INSERT INTO manacommunity.education_timetable_entries(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,teacher_user_id,day_of_week,starts_at,ends_at,effective_from,created_by) VALUES (?,?,?,?,?,?,?,?,'09:00','09:45',?,?)",
                institution, community, northBranch, northSection, year, course, teacherId, today, LocalDate.now().minusMonths(1), adminId);
        for (long[] row : new long[][]{{s1, 1}, {s3, 0}}) {
            long enrollment = jdbc.queryForObject("SELECT id FROM manacommunity.education_student_enrollments WHERE student_id=? AND community_id=?", Long.class, row[0], community);
            jdbc.update("INSERT INTO manacommunity.education_attendance_records(institution_id,community_id,student_id,enrollment_id,section_id,academic_year_id,timetable_entry_id,attendance_date,status,recorded_by) VALUES (?,?,?,?,?,?,?,CURRENT_DATE,?,?)",
                    institution, community, row[0], enrollment, mainSection, year, entryMain, row[1] == 1 ? "PRESENT" : "ABSENT", teacherId);
        }
        long structure = insert("INSERT INTO manacommunity.education_fee_structures(institution_id,community_id,academic_year_id,name,created_by) VALUES (?,?,?,?,?)", institution, community, year, "Tuition", adminId);
        for (Object[] inv : new Object[][]{{s1, 1000, 400, "PARTIAL"}, {s2, 500, 500, "PAID"}}) {
            long fin = jdbc.queryForObject("INSERT INTO public.finance_invoice DEFAULT VALUES RETURNING id", Long.class);
            jdbc.update("INSERT INTO manacommunity.education_fee_invoices(institution_id,community_id,student_id,academic_year_id,structure_id,invoice_id,gross_amount,net_amount,paid_amount,status,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                    institution, community, inv[0], year, structure, fin, inv[1], inv[1], inv[2], inv[3], adminId);
        }
        // a pending attendance correction for a main-campus student
        long record = jdbc.queryForObject("SELECT id FROM manacommunity.education_attendance_records WHERE student_id=? AND community_id=?", Long.class, s1, community);
        jdbc.update("INSERT INTO manacommunity.education_attendance_correction_requests(institution_id,community_id,attendance_record_id,student_id,timetable_entry_id,attendance_date,current_status,requested_status,reason,requested_by) VALUES (?,?,?,?,?,CURRENT_DATE,'PRESENT','LATE','Arrived after the bell',?)",
                institution, community, record, s1, entryMain, teacherId);
    }

    private static void rejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String fragment) {
        assertThatThrownBy(call).isInstanceOf(ResponseStatusException.class).satisfies(e -> {
            ResponseStatusException rse = (ResponseStatusException) e;
            boolean denied = rse.getStatusCode().value() == 403 && String.valueOf(rse.getReason()).startsWith("Permission required") && fragment.equals("PERMISSION");
            assertThat(denied || String.valueOf(rse.getMessage()).contains(fragment)).as("message: %s, expected: %s", rse.getMessage(), fragment).isTrue();
        });
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> roleList(Map<String, Object> catalogue) {
        return (List<Map<String, Object>>) catalogue.get("roles");
    }

    // ------------------------------------------------------------------ 1. catalogue and matrix

    @Test
    @Order(1)
    void catalogueListsEveryRoleAndTheDefaultMatrixMatchesTheCode() {
        Map<String, Object> catalogue = permissions.catalogue(admin, institution);
        List<Map<String, Object>> roles = roleList(catalogue);
        assertThat(roles).hasSize(19);
        assertThat(((List<?>) catalogue.get("permissions"))).hasSize(EducationPermission.values().length);
        assertThat(roles).filteredOn(r -> Boolean.TRUE.equals(r.get("administrator"))).extracting(r -> r.get("code")).containsExactlyInAnyOrder("OWNER", "PRINCIPAL", "ADMIN");
        assertThat(roles).allSatisfy(r -> assertThat(r.get("matchesDefault")).isEqualTo(true));
        assertThat(permissions.catalogue(teacher, institution)).isNotNull();
        rejected(() -> permissions.catalogue(parent, institution), "membership");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_permission_matrix WHERE institution_id=?", Integer.class, institution)).isEqualTo(1);
        assertThat(permissions.myAccess(teacher, institution)).containsEntry("administrator", false);
        assertThat(permissions.myAccess(admin, institution)).containsEntry("administrator", true);
    }

    @Test
    @Order(2)
    void rolesGivePermissionsBeyondTheLegacyOnesAndKeepTheOlderModulesWorking() {
        rejected(() -> permissions.assignRoles(teacher, institution, nurseId, List.of("NURSE")), "PERMISSION");
        rejected(() -> permissions.assignRoles(admin, institution, nurseId, List.of("JANITOR")), "Unknown role");
        rejected(() -> permissions.assignRoles(admin, institution, parentId, List.of("NURSE")), "not found");

        Map<String, Object> nurseResult = permissions.assignRoles(admin, institution, nurseId, List.of("NURSE"));
        assertThat(nurseResult).containsEntry("primaryRole", "STAFF");
        assertThat(health.recordVisit(nurse, institution, Map.of("studentId", s1, "reason", "Headache"))).containsEntry("outcome", "RETURNED_TO_CLASS");

        Map<String, Object> accountantResult = permissions.assignRoles(admin, institution, accountantId, List.of("ACCOUNTANT"));
        assertThat(accountantResult).containsEntry("primaryRole", "FINANCE_OFFICER");
        assertThat(reports.preview(accountant, institution, "FEE_DUES", Map.of()).get("rows")).asList().isNotEmpty();
        rejected(() -> reports.preview(accountant, institution, "MARKS_RANKS", Map.of("examId", "1")), "do not have access");
        rejected(() -> health.recordVisit(accountant, institution, Map.of("studentId", s1, "reason", "x")), "PERMISSION");

        // a coordinator is a legacy teacher by stored role but can approve corrections, which a plain teacher cannot
        permissions.assignRoles(admin, institution, coordinatorId, List.of("COORDINATOR"));
        long pending = jdbc.queryForObject("SELECT id FROM manacommunity.education_attendance_correction_requests WHERE institution_id=? AND status='PENDING'", Long.class, institution);
        rejected(() -> corrections.decide(teacher, institution, pending, Map.of("decision", "APPROVED")), "PERMISSION");
        assertThat(corrections.decide(coordinator, institution, pending, Map.of("decision", "APPROVED", "note", "Checked with the register")).get("status")).isEqualTo("APPROVED");

        // a counsellor reports discipline across sections without being allocated to any
        permissions.assignRoles(admin, institution, counsellorId, List.of("COUNSELLOR"));
        assertThat(discipline.createIncident(counsellor, institution, Map.of("studentId", s2, "title", "Bullying report", "description", "Reported by a classmate")).get("severity")).isEqualTo("MINOR");
        assertThat(discipline.listIncidents(counsellor, institution, null, null, null)).hasSize(1);
    }

    @Test
    @Order(3)
    void aMemberCanHoldSeveralRolesAndTheStrongestLegacyAliasIsStored() {
        Map<String, Object> result = permissions.assignRoles(admin, institution, teacherId, List.of("TEACHER", "LIBRARIAN"));
        assertThat(result).containsEntry("primaryRole", "LIBRARIAN");
        assertThat(result.get("roles").toString()).isEqualTo("[LIBRARIAN, TEACHER]");
        assertThat(access.has(teacher, institution, EducationPermission.LIBRARY_MANAGE)).isTrue();
        assertThat(access.has(teacher, institution, EducationPermission.ATTENDANCE_MARK)).isTrue();
        assertThat(jdbc.queryForObject("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND user_id=?", String.class, institution, teacherId)).isEqualTo("LIBRARIAN");
        assertThat(permissions.members(admin, institution).stream().filter(m -> ((Number) m.get("user_id")).longValue() == teacherId).findFirst().orElseThrow().get("roles").toString()).contains("LIBRARIAN").contains("TEACHER");
        permissions.assignRoles(admin, institution, teacherId, List.of("TEACHER"));
        assertThat(access.has(teacher, institution, EducationPermission.LIBRARY_MANAGE)).isFalse();
    }

    @Test
    @Order(4)
    void accessGuardsStopLockoutsAndOwnerEscalation() {
        rejected(() -> permissions.assignRoles(admin, institution, adminId, List.of("TEACHER")), "last administrator");
        rejected(() -> permissions.assignRoles(admin, institution, secondAdminId, List.of("OWNER")), "Only an owner");
        permissions.assignRoles(admin, institution, secondAdminId, List.of("PRINCIPAL"));
        assertThat(permissions.isAdministrator(secondAdmin, institution)).isTrue();
        // with a second administrator in place the first may step down, and it is recorded
        permissions.assignRoles(secondAdmin, institution, adminId, List.of("ADMIN", "TEACHER"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_role_audit WHERE institution_id=? AND action='ROLES_CHANGED'", Integer.class, institution)).isGreaterThanOrEqualTo(6);
    }

    @Test
    @Order(5)
    void editingTheMatrixTakesEffectAtOnceIsLimitedAndAudited() {
        long slotDay = 3;
        Map<String, Object> slot = Map.of("slotDate", LocalDate.now().plusDays(slotDay).toString(), "startsAt", "10:00", "endsAt", "10:15");
        assertThat(ptm.createSlots(teacher, institution, slot)).hasSize(1);

        List<String> withoutPtm = roleList(permissions.catalogue(admin, institution)).stream().filter(r -> "TEACHER".equals(r.get("code"))).findFirst().map(r -> {
            @SuppressWarnings("unchecked") List<String> p = new java.util.ArrayList<>((List<String>) r.get("permissions"));
            p.remove("PTM_HOST");
            return p;
        }).orElseThrow();
        Map<String, Object> changed = permissions.setRolePermissions(admin, institution, "TEACHER", withoutPtm);
        assertThat(changed.get("removed").toString()).isEqualTo("[PTM_HOST]");
        rejected(() -> ptm.createSlots(teacher, institution, Map.of("slotDate", LocalDate.now().plusDays(slotDay).toString(), "startsAt", "11:00", "endsAt", "11:15")), "PERMISSION");
        assertThat(roleList(permissions.catalogue(admin, institution)).stream().filter(r -> "TEACHER".equals(r.get("code"))).findFirst().orElseThrow().get("matchesDefault")).isEqualTo(false);

        permissions.resetRolePermissions(admin, institution, "TEACHER");
        assertThat(ptm.createSlots(teacher, institution, Map.of("slotDate", LocalDate.now().plusDays(slotDay).toString(), "startsAt", "11:00", "endsAt", "11:15"))).hasSize(1);

        rejected(() -> permissions.setRolePermissions(teacher, institution, "TEACHER", List.of("ATTENDANCE_MARK")), "PERMISSION");
        rejected(() -> permissions.setRolePermissions(admin, institution, "ADMIN", List.of("ATTENDANCE_MARK")), "cannot be edited");
        rejected(() -> permissions.setRolePermissions(admin, institution, "TEACHER", List.of("ROLES_MANAGE")), "can only be held by");
        rejected(() -> permissions.setRolePermissions(admin, institution, "TEACHER", List.of("FLY_PLANES")), "Unknown permission");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_role_audit WHERE institution_id=? AND action='MATRIX_CHANGED'", Integer.class, institution)).isEqualTo(2);
    }

    // ------------------------------------------------------------------ 2. class teacher and campus scope

    @Test
    @Order(6)
    void aClassTeacherGainsTheirSectionWithoutACourseAllocation() {
        rejected(() -> discipline.createIncident(classTeacher, institution, Map.of("studentId", s3, "title", "t", "description", "d")), "allocated sections");
        rejected(() -> permissions.setClassTeacher(admin, institution, mainSection, nurseId), "teaching member");
        rejected(() -> permissions.setClassTeacher(teacher, institution, mainSection, classTeacherId), "PERMISSION");
        permissions.setClassTeacher(admin, institution, mainSection, classTeacherId);
        assertThat(permissions.roles(classTeacher, institution)).extracting(Enum::name).contains("CLASS_TEACHER");
        assertThat(discipline.createIncident(classTeacher, institution, Map.of("studentId", s3, "title", "Out of uniform", "description", "Third time")).get("title")).isEqualTo("Out of uniform");
        rejected(() -> discipline.createIncident(classTeacher, institution, Map.of("studentId", s2, "title", "t", "description", "d")), "allocated sections");
        assertThat(reports.preview(classTeacher, institution, "ATTENDANCE_MONTHLY", Map.of("sectionId", String.valueOf(mainSection), "month", java.time.YearMonth.now().toString())).get("rows")).asList().hasSize(2);
        rejected(() -> reports.preview(classTeacher, institution, "ATTENDANCE_MONTHLY", Map.of("sectionId", String.valueOf(northSection), "month", java.time.YearMonth.now().toString())), "not assigned");
        permissions.setClassTeacher(admin, institution, mainSection, null);
        assertThat(permissions.roles(classTeacher, institution)).extracting(Enum::name).doesNotContain("CLASS_TEACHER");
    }

    @Test
    @Order(7)
    void campusScopeNarrowsWhatAMemberSees() {
        rejected(() -> permissions.setBranchScope(teacher, institution, coordinatorId, List.of(mainBranch)), "PERMISSION");
        rejected(() -> permissions.setBranchScope(admin, institution, coordinatorId, List.of(987654321L)), "does not belong");
        assertThat(permissions.setBranchScope(admin, institution, coordinatorId, List.of(mainBranch))).containsEntry("allCampuses", false);
        assertThat(permissions.branchScope(coordinator, institution)).containsExactly(mainBranch);
        assertThat(permissions.branchScope(admin, institution)).isEmpty();
        assertThat(permissions.setBranchScope(admin, institution, coordinatorId, List.of(mainBranch, mainBranch))).containsEntry("allCampuses", false);
        assertThat(permissions.myAccess(coordinator, institution).get("branchIds").toString()).contains(String.valueOf(mainBranch));
    }

    // ------------------------------------------------------------------ 3. dashboard

    @Test
    @Order(8)
    @SuppressWarnings("unchecked")
    void dashboardShowsEachCampusTotalsAndOnlyWhatARoleMaySee() {
        Map<String, Object> all = dashboard.dashboard(admin, institution, null);
        assertThat(((Map<String, Object>) all.get("scope"))).containsEntry("allCampuses", true);
        List<Map<String, Object>> campuses = (List<Map<String, Object>>) all.get("campuses");
        assertThat(campuses).extracting(c -> c.get("name")).containsExactly("Main Campus", "North Campus");
        Map<String, Object> main = campuses.get(0);
        assertThat(((Map<String, Object>) main.get("students")).get("admitted")).isEqualTo(2L);
        Map<String, Object> mainAttendance = (Map<String, Object>) main.get("attendance");
        assertThat(mainAttendance).containsEntry("present", 0L).containsEntry("late", 1L).containsEntry("absent", 1L).containsEntry("periodsScheduled", 1L).containsEntry("periodsMarked", 1L).containsEntry("periodsPending", 0L);
        Map<String, Object> northAttendance = (Map<String, Object>) campuses.get(1).get("attendance");
        assertThat(northAttendance).containsEntry("marked", 0L).containsEntry("periodsScheduled", 1L).containsEntry("periodsPending", 1L);
        Map<String, Object> fees = (Map<String, Object>) ((Map<String, Object>) all.get("totals")).get("fees");
        assertThat(new java.math.BigDecimal(fees.get("billed").toString())).isEqualByComparingTo("1500");
        assertThat(new java.math.BigDecimal(fees.get("collected").toString())).isEqualByComparingTo("900");
        assertThat(new java.math.BigDecimal(fees.get("outstanding").toString())).isEqualByComparingTo("600");
        assertThat(((Map<String, Object>) ((Map<String, Object>) all.get("totals")).get("attendance")).get("periodsPending")).isEqualTo(1L);
        assertThat(((Map<String, Object>) ((Map<String, Object>) all.get("totals")).get("students")).get("admitted")).isEqualTo(3L);

        List<Map<String, Object>> attention = (List<Map<String, Object>>) all.get("attention");
        assertThat(attention).extracting(i -> i.get("key")).contains("attendanceCorrections", "complaintsOverdue", "purchaseApprovals", "documentsToSign");
        // the correction approved earlier no longer waits for anyone
        assertThat(attention.stream().filter(i -> "attendanceCorrections".equals(i.get("key"))).findFirst().orElseThrow().get("count")).isEqualTo(0L);

        Map<String, Object> northOnly = dashboard.dashboard(admin, institution, northBranch);
        assertThat((List<?>) northOnly.get("campuses")).hasSize(1);
        assertThat(((Map<String, Object>) northOnly.get("scope"))).containsEntry("allCampuses", false);
        assertThat(((Map<String, Object>) ((Map<String, Object>) northOnly.get("totals")).get("students")).get("admitted")).isEqualTo(1L);
        assertThat(((List<Map<String, Object>>) northOnly.get("attention")).stream().map(i -> i.get("key"))).doesNotContain("complaintsOverdue", "purchaseApprovals");

        // an accountant sees money only; a teacher sees no dashboard
        Map<String, Object> money = dashboard.dashboard(accountant, institution, null);
        assertThat(((Map<String, Object>) ((List<?>) money.get("campuses")).get(0))).containsKey("fees");
        assertThat(((Map<String, Object>) ((List<?>) money.get("campuses")).get(0))).doesNotContainKey("students").doesNotContainKey("attendance");
        rejected(() -> dashboard.dashboard(teacher, institution, null), "PERMISSION");
        rejected(() -> dashboard.dashboard(parent, institution, null), "PERMISSION");

        // the coordinator is scoped to the main campus
        Map<String, Object> scoped = dashboard.dashboard(coordinator, institution, null);
        assertThat((List<?>) scoped.get("campuses")).hasSize(1);
        assertThat(((Map<String, Object>) scoped.get("scope"))).containsEntry("scoped", true).containsEntry("allCampuses", false);
        assertThat(scoped.get("totals")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP).doesNotContainKey("fees");
        rejected(() -> dashboard.dashboard(coordinator, institution, northBranch), "do not have access");
        assertThat(((List<Map<String, Object>>) scoped.get("attention")).stream().map(i -> i.get("key"))).doesNotContain("complaintsOverdue", "purchaseApprovals", "documentsToSign");
    }

    @Test
    @Order(9)
    @SuppressWarnings("unchecked")
    void campusComparisonReportFollowsScopeAndCannotBeWidenedFromTheRequest() {
        List<Map<String, Object>> rows = (List<Map<String, Object>>) reports.preview(admin, institution, "CAMPUS_COMPARISON", Map.of()).get("rows");
        assertThat(rows).extracting(r -> r.get("branch")).containsExactly("Main Campus", "North Campus");
        assertThat(rows.get(0).get("admitted").toString()).isEqualTo("2");
        assertThat(new java.math.BigDecimal(rows.get(0).get("fee_billed").toString())).isEqualByComparingTo("1000");
        assertThat(new java.math.BigDecimal(rows.get(0).get("collection_percent").toString())).isEqualByComparingTo("40");

        permissions.assignRoles(admin, institution, accountantId, List.of("ACCOUNTANT"));
        permissions.setBranchScope(admin, institution, accountantId, List.of(northBranch));
        // a scoped accountant gets only their campus, even if the request asks for everything
        List<Map<String, Object>> scoped = (List<Map<String, Object>>) reports.preview(accountant, institution, "CAMPUS_COMPARISON", Map.of("_branchIds", mainBranch + "," + northBranch)).get("rows");
        assertThat(scoped).extracting(r -> r.get("branch")).containsExactly("North Campus");
        rejected(() -> reports.preview(teacher, institution, "CAMPUS_COMPARISON", Map.of()), "do not have access");
        EducationReportService.Export xlsx = reports.export(admin, institution, "CAMPUS_COMPARISON", "xlsx", Map.of());
        assertThat(new String(xlsx.bytes(), 0, 2)).isEqualTo("PK");
        permissions.setBranchScope(admin, institution, accountantId, List.of());
    }

    @Test
    @Order(10)
    void institutionAnalyticsNoLongerFailsOnTheLibraryLoanColumn() {
        Map<String, Object> analytics = new EducationCareerService(jdbc, null).analytics(admin, institution);
        assertThat(analytics).containsKeys("students", "attendance", "finance", "campus");
        assertThat(analytics.get("campus").toString()).contains("active_loans");
    }
}
