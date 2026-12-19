package com.manacommunity.api.education;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.education.service.EducationAccessSupport;
import com.manacommunity.api.education.service.EducationDashboardService;
import com.manacommunity.api.education.service.EducationDocumentService;
import com.manacommunity.api.education.service.EducationHouseService;
import com.manacommunity.api.education.service.EducationHrBridgeService;
import com.manacommunity.api.education.service.EducationHrGateway;
import com.manacommunity.api.education.service.EducationModuleGateService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Behavioural verification of the P2 gap services (houses and points, document templates/signatures/expiry, HR bridge) against a
 * real PostgreSQL schema with migrations V615-V638, V711-V719 and the HRM tables (V307, V312, V322) applied.
 *
 * <p>Opt-in like the P0 and P1 tests: {@code EDU_P0_LIVE_DB=true} and {@code DB_PASSWORD}, on a scratch database where
 * {@code app_user} / {@code community} accept minimal inserts. HR writes go through a fake gateway that inserts HR rows directly, so
 * the bridge logic and its SQL are verified against the real HR tables without starting the JPA stack.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EducationP2GapsLiveDbVerificationTest {
    static JdbcTemplate jdbc;
    static EducationHouseService houses;
    static EducationDocumentService documents;
    static EducationHrBridgeService bridge;

    static long community, institution, year, section, course, branch, s1, s2, s3, hrOrg;
    static long adminId, teacherId, outsiderId, parentId, otherParentId, studentUserId;
    static UserPrincipal admin, teacher, outsiderTeacher, parent, otherParent, studentUser;

    @BeforeAll
    static void connectAndSeed() {
        assumeTrue("true".equalsIgnoreCase(System.getenv("EDU_P0_LIVE_DB")) && System.getenv("DB_PASSWORD") != null,
                "Set EDU_P0_LIVE_DB=true and DB_PASSWORD to run against a scratch PostgreSQL");
        String url = System.getenv("DB_URL") != null ? System.getenv("DB_URL") : "jdbc:postgresql://localhost:5432/manacommunity?currentSchema=manacommunity";
        String user = System.getenv("DB_USERNAME") != null ? System.getenv("DB_USERNAME") : "postgres";
        jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, System.getenv("DB_PASSWORD")));
        EducationAccessSupport access = new EducationAccessSupport(jdbc);
        EducationModuleGateService gate = new EducationModuleGateService(jdbc, new ObjectMapper());
        EducationDashboardService dashboard = new EducationDashboardService(jdbc, null);
        houses = new EducationHouseService(jdbc, access, gate, dashboard);
        documents = new EducationDocumentService(jdbc, new ObjectMapper(), access, gate, dashboard);
        ReflectionTestUtils.setField(documents, "hmacSecret", "p2-test-secret-" + System.nanoTime());
        bridge = new EducationHrBridgeService(jdbc, access, gate, new FakeHrGateway());
        seed();
    }

    /** Inserts HR rows directly, mimicking what HrEmployeeService / HrOffboardingService do. */
    static class FakeHrGateway implements EducationHrGateway {
        @Override
        public long createEmployee(long org, long communityId, long manaUserId, String first, String last, String email, String phone, String type,
                                   LocalDate joining, Long designationId, Long departmentId, Long branchId, long createdBy) {
            long next = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.hr_employees WHERE organization_id=?", Long.class, org) + 1;
            return jdbc.queryForObject("INSERT INTO manacommunity.hr_employees(organization_id,mana_user_id,employee_code,first_name,last_name,work_email,employment_type,joining_date) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                    Long.class, org, manaUserId, "EMP-" + String.format("%04d", next), first, last, email, type, joining == null ? null : java.sql.Date.valueOf(joining));
        }

        @Override
        public void startOffboarding(long org, long employeeId, String status, LocalDate exitDate) {
            jdbc.update("UPDATE manacommunity.hr_employees SET employment_status=?, exit_date=? WHERE id=? AND organization_id=?", status, java.sql.Date.valueOf(exitDate), employeeId, org);
            jdbc.update("INSERT INTO manacommunity.hr_offboarding_tasks(organization_id,employee_id,task_title,category,due_date) VALUES (?,?,?,?,?)", org, employeeId, "Return assets", "ASSETS", java.sql.Date.valueOf(exitDate));
        }
    }

    private static long insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", Long.class, args);
    }

    private static long newUser(String prefix) {
        return insert("INSERT INTO manacommunity.app_user(email, full_name, phone) VALUES (?,?,?)", prefix + "-" + System.nanoTime() + "@p2.test", "Person " + prefix, "9000000000");
    }

    private static UserPrincipal principal(long id) {
        return new UserPrincipal(id, "u" + id + "@p2.test", "x", List.of(new SimpleGrantedAuthority("ROLE_USER")), null, community);
    }

    private static void member(long userId, String role) {
        jdbc.update("INSERT INTO manacommunity.education_institution_members(institution_id,community_id,user_id,role,created_by) VALUES (?,?,?,?,?)", institution, community, userId, role, adminId);
    }

    private static long student(String admission, String given, String family) {
        long id = insert("INSERT INTO manacommunity.education_students(institution_id,community_id,branch_id,admission_number,given_name,family_name,admission_date,status,created_by) VALUES (?,?,?,?,?,?,CURRENT_DATE,'ADMITTED',?)",
                institution, community, branch, admission, given, family, adminId);
        jdbc.update("INSERT INTO manacommunity.education_student_enrollments(institution_id,community_id,student_id,branch_id,section_id,academic_year_id,created_by) VALUES (?,?,?,?,?,?,?)", institution, community, id, branch, section, year, adminId);
        return id;
    }

    private static void seed() {
        community = jdbc.queryForObject("INSERT INTO manacommunity.community DEFAULT VALUES RETURNING id", Long.class);
        adminId = newUser("admin");
        teacherId = newUser("teacher");
        outsiderId = newUser("outsider");
        parentId = newUser("parent");
        otherParentId = newUser("other");
        studentUserId = newUser("studentacct");
        institution = insert("INSERT INTO manacommunity.education_institutions(community_id,name,code,institution_type,contact_name,contact_email,created_by) VALUES (?,?,?,?,?,?,?)",
                community, "P2 School", "P2" + System.nanoTime(), "SCHOOL", "Contact", "c@p2.test", adminId);
        jdbc.update("UPDATE manacommunity.education_institutions SET status='VERIFIED' WHERE id=?", institution);
        member(adminId, "ADMIN");
        member(teacherId, "TEACHER");
        member(outsiderId, "TEACHER");
        admin = principal(adminId);
        teacher = principal(teacherId);
        outsiderTeacher = principal(outsiderId);
        parent = principal(parentId);
        otherParent = principal(otherParentId);
        studentUser = principal(studentUserId);
        branch = insert("INSERT INTO manacommunity.education_branches(institution_id,community_id,code,name,created_by) VALUES (?,?,?,?,?)", institution, community, "MAIN", "Main", adminId);
        year = insert("INSERT INTO manacommunity.education_academic_years(institution_id,community_id,name,starts_on,ends_on,status,created_by) VALUES (?,?,?,?,?,'ACTIVE',?)",
                institution, community, "2026-27", LocalDate.now().minusMonths(6), LocalDate.now().plusMonths(6), adminId);
        long cls = insert("INSERT INTO manacommunity.education_classes(institution_id,community_id,branch_id,grade_level,name,code,created_by) VALUES (?,?,?,?,?,?,?)", institution, community, branch, "5", "Class 5", "C5", adminId);
        section = insert("INSERT INTO manacommunity.education_sections(institution_id,community_id,branch_id,class_id,academic_year_id,name,capacity,created_by) VALUES (?,?,?,?,?,?,40,?)", institution, community, branch, cls, year, "A", adminId);
        course = insert("INSERT INTO manacommunity.education_courses(institution_id,community_id,code,name,created_by) VALUES (?,?,?,?,?)", institution, community, "MATH", "Maths", adminId);
        s1 = student("P2A", "Asha", "Rao");
        s2 = student("P2B", "Bala", "Krishnan");
        s3 = student("P2C", "Chitra", "Devi");
        jdbc.update("INSERT INTO manacommunity.education_student_guardians(institution_id,community_id,student_id,guardian_user_id,relationship,status,portal_access,created_by) VALUES (?,?,?,?,?,'ACTIVE',TRUE,?)", institution, community, s1, parentId, "MOTHER", adminId);
        jdbc.update("INSERT INTO manacommunity.education_teacher_allocations(institution_id,community_id,branch_id,academic_year_id,section_id,course_id,teacher_user_id,allocated_by) VALUES (?,?,?,?,?,?,?,?)", institution, community, branch, year, section, course, teacherId, adminId);
        jdbc.update("INSERT INTO manacommunity.education_student_accounts(institution_id,community_id,student_id,user_id,linked_by) VALUES (?,?,?,?,?)", institution, community, s3, studentUserId, adminId);
        hrOrg = insert("INSERT INTO manacommunity.hr_organizations(community_id,organization_name,organization_type) VALUES (?,?,?)", community, "P2 School HR", "SCHOOL");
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

    private static long id(Map<String, Object> row) {
        return ((Number) row.get("id")).longValue();
    }

    private static long notifications(long userId, String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_notifications WHERE recipient_user_id=? AND notification_type=?", Long.class, userId, type);
    }

    // ------------------------------------------------------------------ houses

    @Test
    @Order(1)
    void housesBalanceMembersAndEnforcePointRules() {
        rejected(() -> houses.createHouse(teacher, institution, Map.of("name", "Red")), "administrator");
        Map<String, Object> red = houses.createHouse(admin, institution, Map.of("name", "Red", "color", "#C0392B"));
        rejected(() -> houses.createHouse(admin, institution, Map.of("name", "Red")), "already exists");
        rejected(() -> houses.createHouse(admin, institution, Map.of("name", "Odd", "color", "red")), "color");
        rejected(() -> houses.autoAssign(admin, institution, Map.of()), "at least two");
        Map<String, Object> blue = houses.createHouse(admin, institution, Map.of("name", "Blue", "color", "#2471A3"));

        assertThat(houses.autoAssign(admin, institution, Map.of())).containsEntry("placed", 3);
        assertThat(houses.autoAssign(admin, institution, Map.of())).containsEntry("placed", 0);
        List<Map<String, Object>> members = houses.members(teacher, institution, null, null);
        assertThat(members).hasSize(3);
        assertThat(members.stream().filter(m -> "Red".equals(m.get("house_name"))).count()).isBetween(1L, 2L);
        rejected(() -> houses.members(parent, institution, null, null), "Staff access");

        // pin the members so the arithmetic below is deterministic: s1 and s2 in Red, s3 in Blue
        houses.assignStudents(admin, institution, id(red), Map.of("studentIds", List.of(s1, s2)));
        houses.assignStudents(admin, institution, id(blue), Map.of("studentIds", List.of(s3)));

        List<Map<String, Object>> cats = houses.categories(admin, institution);
        assertThat(cats).hasSize(6);
        long academic = cats.stream().filter(c -> "ACADEMIC".equals(c.get("code"))).mapToLong(c -> id(c)).findFirst().orElseThrow();
        long discipline = cats.stream().filter(c -> "DISCIPLINE".equals(c.get("code"))).mapToLong(c -> id(c)).findFirst().orElseThrow();
        long sports = cats.stream().filter(c -> "SPORTS".equals(c.get("code"))).mapToLong(c -> id(c)).findFirst().orElseThrow();

        Map<String, Object> first = houses.award(teacher, institution, Map.of("studentId", s1, "categoryId", academic, "reason", "Topped the quiz"));
        assertThat(((Number) first.get("points")).intValue()).isEqualTo(5);
        assertThat(notifications(parentId, "HOUSE_POINTS")).isEqualTo(1);
        rejected(() -> houses.award(outsiderTeacher, institution, Map.of("studentId", s1, "categoryId", academic, "reason", "x")), "allocated sections");
        rejected(() -> houses.award(teacher, institution, Map.of("houseId", id(red), "categoryId", academic, "reason", "x")), "without naming a student");
        rejected(() -> houses.award(teacher, institution, Map.of("studentId", s1, "categoryId", academic, "points", -3, "reason", "x")), "does not allow deductions");
        rejected(() -> houses.award(teacher, institution, Map.of("studentId", s1, "categoryId", academic, "points", 500, "reason", "x")), "at most");
        houses.award(teacher, institution, Map.of("studentId", s1, "categoryId", academic, "points", 5, "reason", "Neat work"));
        houses.award(teacher, institution, Map.of("studentId", s1, "categoryId", academic, "points", 5, "reason", "Helpful"));
        houses.award(teacher, institution, Map.of("studentId", s2, "categoryId", academic, "points", 5, "reason", "Group project"));
        rejected(() -> houses.award(teacher, institution, Map.of("studentId", s2, "categoryId", academic, "points", 5, "reason", "One too many")), "Daily limit");
        houses.award(teacher, institution, Map.of("studentId", s3, "categoryId", discipline, "points", -5, "reason", "Late"));
        houses.award(admin, institution, Map.of("houseId", id(blue), "categoryId", sports, "points", 30, "reason", "Won the relay"));

        // Red: 5+5+5+5 = 20; Blue: -5 + 30 = 25
        List<Map<String, Object>> board = houses.leaderboard(otherParentMember(), institution, null, null, null);
        assertThat(board).extracting(r -> r.get("name")).containsExactly("Blue", "Red");
        assertThat(((Number) board.get(0).get("total_points")).intValue()).isEqualTo(25);
        assertThat(((Number) board.get(1).get("total_points")).intValue()).isEqualTo(20);
        assertThat(board.get(0)).containsEntry("rank", 1);
        rejected(() -> houses.leaderboard(otherParent, institution, null, null, null), "access is required");
        assertThat(houses.leaderboard(studentUser, institution, null, null, null)).hasSize(2);
        assertThat(houses.leaderboard(parent, institution, null, null, null)).hasSize(2);
        assertThat(houses.leaderboard(admin, institution, null, LocalDate.now().plusDays(1), LocalDate.now().plusDays(2)).get(0).get("total_points")).isEqualTo(0L);

        // reversal keeps the ledger append-only
        long firstId = id(first);
        rejected(() -> houses.reverse(teacher, institution, firstId, Map.of("reason", "oops")), "administrator");
        Map<String, Object> reversal = houses.reverse(admin, institution, firstId, Map.of("reason", "Awarded to the wrong student"));
        assertThat(((Number) reversal.get("points")).intValue()).isEqualTo(-5);
        rejected(() -> houses.reverse(admin, institution, firstId, Map.of("reason", "again")), "already been reversed");
        rejected(() -> houses.reverse(admin, institution, id(reversal), Map.of("reason", "undo")), "cannot itself be reversed");
        assertThatThrownBy(() -> jdbc.update("UPDATE manacommunity.education_house_points SET points=99 WHERE id=?", firstId)).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM manacommunity.education_house_points WHERE id=?", firstId)).hasMessageContaining("append-only");
        assertThat(houses.leaderboard(admin, institution, null, null, null).stream().filter(r -> "Red".equals(r.get("name"))).findFirst().orElseThrow().get("total_points")).isEqualTo(15L);

        // automated sources award once per (source, student)
        houses.awardFromSource(institution, community, s2, "SPORTS", 10, "Match MVP", "SPORTS", 777L, adminId);
        houses.awardFromSource(institution, community, s2, "SPORTS", 10, "Match MVP", "SPORTS", 777L, adminId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_house_points WHERE source_type='SPORTS' AND source_id=777 AND student_id=?", Integer.class, s2)).isEqualTo(1);

        assertThat(houses.studentContribution(parent, institution, s1)).containsEntry("points", 10L);
        rejected(() -> houses.studentContribution(otherParent, institution, s1), "Staff or guardian");
        assertThat(houses.ledger(parent, institution, null, null)).allSatisfy(r -> assertThat(((Number) r.get("student_id")).longValue()).isEqualTo(s1));
    }

    /** A principal that can read the leaderboard: the teacher member. */
    private static UserPrincipal otherParentMember() {
        return teacher;
    }

    // ------------------------------------------------------------------ documents

    @Test
    @Order(2)
    void documentsRenderSafelySignVerifyAndExpire() {
        String body = "This is to certify that {{student.name}} (Admission {{student.admission_number}}) of {{institution.name}} is a bonafide student of class {{student.class}} "
                + "for {{student.academic_year}}. Issued for {{extra.purpose}} on {{today}}. Guardian: {{guardian.name}}. Number {{doc.number}}.";
        rejected(() -> documents.saveTemplate(teacher, institution, Map.of("code", "BONAFIDE", "title", "Bonafide", "body", body)), "administrator");
        rejected(() -> documents.saveTemplate(admin, institution, Map.of("code", "BAD", "title", "Bad", "body", "Salary of {{student.salary}} is certified here for the record.")), "not available");
        rejected(() -> documents.saveTemplate(admin, institution, Map.of("code", "BAD2", "title", "Bad", "body", "Staff {{staff.name}} is certified here for the student record now.")), "not available");
        rejected(() -> documents.saveTemplate(admin, institution, Map.of("code", "BAD3", "title", "Bad", "body", "Broken {{ student name }} placeholder syntax in this template body.")), "Unrecognised");
        Map<String, Object> template = documents.saveTemplate(admin, institution, Map.of("code", "bonafide", "title", "Bonafide Certificate", "docType", "BONAFIDE", "body", body, "validityDays", 365));
        assertThat(template).containsEntry("code", "BONAFIDE");
        assertThat(documents.templates(teacher, institution)).hasSize(1);
        rejected(() -> documents.templates(parent, institution), "required");

        Map<String, Object> preview = documents.preview(admin, institution, Map.of("templateId", id(template), "studentId", s1, "extra", Map.of("purpose", "bank account")));
        assertThat((String) preview.get("text")).contains("Asha Rao").contains("Class 5").contains("2026-27").contains("bank account");
        rejected(() -> documents.preview(admin, institution, Map.of("templateId", id(template), "studentId", s1)), "extra.purpose");

        Map<String, Object> doc = documents.generate(admin, institution, Map.of("templateId", id(template), "studentId", s1, "extra", Map.of("purpose", "bank {{student.name}} \u0007 account")));
        long docId = id(doc);
        assertThat(doc.get("status")).isEqualTo("PENDING_SIGNATURE");
        assertThat((String) doc.get("doc_number")).startsWith("DOC-");
        assertThat((String) doc.get("rendered_text")).contains("bank {{student.name}}   account");
        assertThat(documents.list(parent, institution, null, null)).isEmpty();
        rejected(() -> documents.get(parent, institution, docId), "not available");
        assertThat(new String(documents.pdf(admin, institution, docId), 0, 4)).isEqualTo("%PDF");

        rejected(() -> documents.sign(teacher, institution, docId), "not allowed");
        rejected(() -> documents.sign(parent, institution, docId), "only after it is issued");
        Map<String, Object> signed = documents.sign(admin, institution, docId);
        assertThat(signed.get("status")).isEqualTo("ISSUED");
        assertThat(java.sql.Date.valueOf(LocalDate.now().plusDays(365)).toString()).isEqualTo(signed.get("expires_on").toString());
        assertThat(notifications(parentId, "DOCUMENT_ISSUED")).isEqualTo(1);
        rejected(() -> documents.sign(admin, institution, docId), "already issued");
        assertThat(documents.list(parent, institution, null, null)).hasSize(1);
        assertThat(new String(documents.pdf(parent, institution, docId), 0, 4)).isEqualTo("%PDF");
        rejected(() -> documents.get(otherParent, institution, docId), "cannot view");
        Map<String, Object> acknowledged = documents.sign(parent, institution, docId);
        @SuppressWarnings("unchecked") List<Map<String, Object>> sigs = (List<Map<String, Object>>) acknowledged.get("signature_list");
        assertThat(sigs).extracting(s -> s.get("signer_role")).containsExactly("PRINCIPAL", "GUARDIAN");
        rejected(() -> documents.sign(parent, institution, docId), "already signed");

        assertThat(documents.integrity(admin, institution, docId)).containsEntry("allValid", true);
        String token = ((String) doc.get("verification_token")).trim();
        Map<String, Object> verified = documents.verifyPublic(token);
        assertThat(verified).containsEntry("valid", true).containsEntry("holder", "Asha R.").containsEntry("signatures", 2L);
        assertThat(verified).doesNotContainKeys("student_id", "rendered_text");
        rejected(() -> documents.verifyPublic("not-a-token"), "not found");
        rejected(() -> documents.verifyPublic("0".repeat(48)), "not found");

        // tampering with the stored text is detected
        String original = (String) doc.get("rendered_text");
        jdbc.update("UPDATE manacommunity.education_generated_documents SET rendered_text=? WHERE id=?", original + " (edited)", docId);
        assertThat(documents.integrity(admin, institution, docId)).containsEntry("contentIntact", false).containsEntry("allValid", false);
        jdbc.update("UPDATE manacommunity.education_generated_documents SET rendered_text=? WHERE id=?", original, docId);
        assertThat(documents.integrity(admin, institution, docId)).containsEntry("allValid", true);

        rejected(() -> documents.revoke(teacher, institution, docId, Map.of("reason", "x")), "administrator");
        assertThat(documents.revoke(admin, institution, docId, Map.of("reason", "Issued in error")).get("status")).isEqualTo("REVOKED");
        assertThat(documents.verifyPublic(token)).containsEntry("valid", false).containsEntry("status", "REVOKED");
        assertThat(documents.list(parent, institution, null, null)).isEmpty();
        rejected(() -> documents.sign(admin, institution, docId), "revoked");
    }

    @Test
    @Order(3)
    void transferCertificateRequiresClearanceAndOverrideIsRecorded() {
        String body = "Transfer certificate for {{student.name}} of {{student.class}}. Reason for leaving: {{extra.reason}}. Number {{doc.number}}.";
        Map<String, Object> template = documents.saveTemplate(admin, institution, Map.of("code", "TC", "title", "Transfer Certificate", "docType", "TRANSFER_CERTIFICATE", "body", body, "requiresSignature", false));
        long structure = insert("INSERT INTO manacommunity.education_fee_structures(institution_id,community_id,academic_year_id,name,created_by) VALUES (?,?,?,?,?)", institution, community, year, "Tuition", adminId);
        long invoice = jdbc.queryForObject("INSERT INTO public.finance_invoice DEFAULT VALUES RETURNING id", Long.class);
        jdbc.update("INSERT INTO manacommunity.education_fee_invoices(institution_id,community_id,student_id,academic_year_id,structure_id,invoice_id,gross_amount,net_amount,paid_amount,status,created_by) VALUES (?,?,?,?,?,?,1000,1000,400,'PARTIAL',?)",
                institution, community, s2, year, structure, invoice, adminId);

        Map<String, Object> req = Map.of("templateId", id(template), "studentId", s2, "extra", Map.of("reason", "Relocation"));
        rejected(() -> documents.generate(admin, institution, req), "Clearance pending");
        rejected(() -> documents.generate(admin, institution, Map.of("templateId", id(template), "studentId", s2, "extra", Map.of("reason", "Relocation"), "overrideClearance", true)), "overrideReason");
        Map<String, Object> issued = documents.generate(admin, institution, Map.of("templateId", id(template), "studentId", s2, "extra", Map.of("reason", "Relocation"),
                "overrideClearance", true, "overrideReason", "Dues will be paid by the guardian next week"));
        assertThat(issued.get("status")).isEqualTo("ISSUED");
        assertThat(String.valueOf(issued.get("data_snapshot"))).contains("clearanceOverride");
        // a student with no dues, loans or fines is cleared without an override
        assertThat(documents.generate(admin, institution, Map.of("templateId", id(template), "studentId", s3, "extra", Map.of("reason", "Relocation"))).get("status")).isEqualTo("ISSUED");
    }

    @Test
    @Order(4)
    void expiringDocumentsAreListedAndAdministratorsNotifiedOnce() {
        long uploaded = insert("INSERT INTO manacommunity.education_student_documents(institution_id,community_id,student_id,media_id,document_type,display_name,uploaded_by) VALUES (?,?,?,gen_random_uuid(),?,?,?)",
                institution, community, s1, "ID_PROOF", "Passport", adminId);
        rejected(() -> documents.setStudentDocumentExpiry(teacher, institution, uploaded, Map.of("expiresOn", LocalDate.now().plusDays(10).toString())), "administrator");
        documents.setStudentDocumentExpiry(admin, institution, uploaded, Map.of("expiresOn", LocalDate.now().plusDays(10).toString()));
        List<Map<String, Object>> expiring = documents.expiring(admin, institution, 30);
        assertThat(expiring).hasSize(1);
        assertThat(expiring.get(0)).containsEntry("source", "UPLOADED").containsEntry("title", "Passport");
        rejected(() -> documents.expiring(teacher, institution, 30), "administrator");
        long before = notifications(adminId, "DOCUMENT_EXPIRING");
        assertThat(documents.notifyExpiring(institution, community)).isEqualTo(1);
        assertThat(documents.notifyExpiring(institution, community)).isZero();
        assertThat(notifications(adminId, "DOCUMENT_EXPIRING")).isEqualTo(before + 1);
        documents.setStudentDocumentExpiry(admin, institution, uploaded, Map.of("expiresOn", LocalDate.now().plusDays(12).toString()));
        assertThat(documents.notifyExpiring(institution, community)).isEqualTo(1);

        // signing fails closed when no key is configured
        EducationDocumentService unconfigured = new EducationDocumentService(jdbc, new ObjectMapper(), new EducationAccessSupport(jdbc),
                new EducationModuleGateService(jdbc, new ObjectMapper()), new EducationDashboardService(jdbc, null));
        Map<String, Object> template = documents.saveTemplate(admin, institution, Map.of("code", "NOC", "title", "No Objection", "docType", "NOC", "body", "No objection is raised for {{student.name}} to attend the trip. Number {{doc.number}}."));
        long pending = id(documents.generate(admin, institution, Map.of("templateId", id(template), "studentId", s1)));
        rejected(() -> unconfigured.sign(admin, institution, pending), "not configured");
    }

    // ------------------------------------------------------------------ HR bridge

    @Test
    @Order(5)
    void hrBridgeLinksProvisionsAndReadsThroughWithoutSensitiveData() {
        rejected(() -> bridge.status(teacher, institution), "administrator");
        Map<String, Object> before = bridge.status(admin, institution);
        assertThat(before).containsEntry("linked", false);
        assertThat(before.get("availableOrganisations").toString()).contains("P2 School HR");
        rejected(() -> bridge.provision(admin, institution, Map.of("allUnlinked", true)), "Link this institution");

        long foreignCommunity = jdbc.queryForObject("INSERT INTO manacommunity.community DEFAULT VALUES RETURNING id", Long.class);
        long foreignOrg = insert("INSERT INTO manacommunity.hr_organizations(community_id,organization_name,organization_type) VALUES (?,?,?)", foreignCommunity, "Other community HR", "SCHOOL");
        rejected(() -> bridge.link(admin, institution, Map.of("hrOrganizationId", foreignOrg)), "not found in this community");
        rejected(() -> bridge.link(teacher, institution, Map.of("hrOrganizationId", hrOrg)), "administrator");
        assertThat(bridge.link(admin, institution, Map.of("hrOrganizationId", hrOrg))).containsEntry("linked", true);
        rejected(() -> bridge.link(admin, institution, Map.of("hrOrganizationId", hrOrg)), "already linked");

        Map<String, Object> provisioned = bridge.provision(admin, institution, Map.of("allUnlinked", true, "employmentType", "FULL_TIME"));
        assertThat((List<?>) provisioned.get("created")).hasSize(3);
        assertThat((List<?>) bridge.provision(admin, institution, Map.of("allUnlinked", true)).get("created")).isEmpty();
        Map<String, Object> again = bridge.provision(admin, institution, Map.of("userIds", List.of(teacherId, parentId)));
        assertThat(again.get("skipped").toString()).contains("Already linked").contains("Not an active member");
        List<Map<String, Object>> directory = bridge.directory(admin, institution);
        assertThat(directory).hasSize(3).allSatisfy(r -> assertThat(r.get("employee_code")).isNotNull());
        assertThat(directory.get(0)).doesNotContainKeys("monthly_salary", "personal_email");

        // vacancies and applicants (counts only)
        long open = insert("INSERT INTO manacommunity.hr_job_postings(organization_id,title,department,status,openings,posted_date) VALUES (?,?,?,'OPEN',2,CURRENT_DATE)", hrOrg, "Maths teacher", "Academics");
        insert("INSERT INTO manacommunity.hr_job_postings(organization_id,title,status,posted_date,closing_date) VALUES (?,?,'OPEN',CURRENT_DATE,CURRENT_DATE - 1)", hrOrg, "Expired role");
        insert("INSERT INTO manacommunity.hr_job_postings(organization_id,title,status) VALUES (?,?,'DRAFT')", hrOrg, "Draft role");
        jdbc.update("INSERT INTO manacommunity.hr_applicants(organization_id,job_posting_id,first_name,last_name,email,applied_date) VALUES (?,?,?,?,?,CURRENT_DATE)", hrOrg, open, "Ravi", "K", "ravi@example.test");
        List<Map<String, Object>> vacancies = bridge.vacancies(admin, institution);
        assertThat(vacancies).hasSize(3);
        Map<String, Object> maths = vacancies.stream().filter(v -> "Maths teacher".equals(v.get("title"))).findFirst().orElseThrow();
        assertThat(((Number) maths.get("applicants")).intValue()).isEqualTo(1);
        assertThat(maths).doesNotContainKeys("email", "min_salary", "max_salary");
        String code = jdbc.queryForObject("SELECT code FROM manacommunity.education_institutions WHERE id=?", String.class, institution);
        List<Map<String, Object>> publicList = bridge.publicVacancies(code);
        assertThat(publicList).hasSize(1);
        assertThat(publicList.get(0)).containsEntry("title", "Maths teacher").doesNotContainKeys("min_salary", "applicants", "email");
        assertThat(bridge.publicVacancies("NO-SUCH-CODE")).isEmpty();
        jdbc.update("UPDATE manacommunity.education_institutions SET status='SUBMITTED' WHERE id=?", institution);
        assertThat(bridge.publicVacancies(code)).isEmpty();
        jdbc.update("UPDATE manacommunity.education_institutions SET status='VERIFIED' WHERE id=?", institution);

        // appraisal progress: counts only
        long cycle = insert("INSERT INTO manacommunity.hr_appraisal_cycles(organization_id,name,period_start,period_end,status) VALUES (?,?,CURRENT_DATE - 100,CURRENT_DATE + 100,'ACTIVE')", hrOrg, "2026 annual");
        long teacherEmployee = jdbc.queryForObject("SELECT hr_employee_id FROM manacommunity.education_staff_links WHERE institution_id=? AND user_id=?", Long.class, institution, teacherId);
        long outsiderEmployee = jdbc.queryForObject("SELECT hr_employee_id FROM manacommunity.education_staff_links WHERE institution_id=? AND user_id=?", Long.class, institution, outsiderId);
        jdbc.update("INSERT INTO manacommunity.hr_appraisal_forms(organization_id,employee_id,appraisal_cycle_id,status,self_rating,manager_comments) VALUES (?,?,?,'PENDING_SELF',NULL,NULL)", hrOrg, teacherEmployee, cycle);
        jdbc.update("INSERT INTO manacommunity.hr_appraisal_forms(organization_id,employee_id,appraisal_cycle_id,status,self_rating,manager_comments) VALUES (?,?,?,'COMPLETED',4,'Confidential remark')", hrOrg, outsiderEmployee, cycle);
        Map<String, Object> progress = bridge.appraisals(admin, institution).get(0);
        assertThat(((Number) progress.get("forms")).intValue()).isEqualTo(2);
        assertThat(((Number) progress.get("pending_self")).intValue()).isEqualTo(1);
        assertThat(((Number) progress.get("completed")).intValue()).isEqualTo(1);
        assertThat(progress.toString()).doesNotContain("Confidential");

        // offboarding
        rejected(() -> bridge.offboard(admin, institution, Map.of("userId", adminId)), "yourself");
        rejected(() -> bridge.offboard(admin, institution, Map.of("userId", parentId)), "not found");
        rejected(() -> bridge.offboard(admin, institution, Map.of("userId", teacherId, "status", "FIRED")), "RESIGNED");
        Map<String, Object> resigned = bridge.offboard(admin, institution, Map.of("userId", teacherId, "status", "RESIGNED", "exitDate", LocalDate.now().plusDays(20).toString()));
        assertThat(resigned).containsEntry("accessEnded", false);
        assertThat(jdbc.queryForObject("SELECT employment_status FROM manacommunity.hr_employees WHERE id=?", String.class, teacherEmployee)).isEqualTo("RESIGNED");
        assertThat(jdbc.queryForObject("SELECT status FROM manacommunity.education_institution_members WHERE institution_id=? AND user_id=?", String.class, institution, teacherId)).isEqualTo("ACTIVE");
        rejected(() -> bridge.offboard(admin, institution, Map.of("userId", teacherId)), "already been started");
        assertThat(notifications(teacherId, "STAFF_OFFBOARDING")).isEqualTo(1);
        Map<String, Object> terminated = bridge.offboard(admin, institution, Map.of("userId", outsiderId, "status", "TERMINATED"));
        assertThat(terminated).containsEntry("accessEnded", true);
        assertThat(jdbc.queryForObject("SELECT status FROM manacommunity.education_institution_members WHERE institution_id=? AND user_id=?", String.class, institution, outsiderId)).isEqualTo("INACTIVE");
        assertThat(bridge.pendingOffboarding(admin, institution)).hasSize(2);

        assertThat(bridge.unlink(admin, institution)).containsEntry("linked", false);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_staff_links WHERE institution_id=?", Integer.class, institution)).isZero();
    }
}
