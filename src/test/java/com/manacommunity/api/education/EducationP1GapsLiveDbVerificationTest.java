package com.manacommunity.api.education;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.education.service.EducationAccessSupport;
import com.manacommunity.api.education.service.EducationAdmissionsPipelineService;
import com.manacommunity.api.education.service.EducationCampusService;
import com.manacommunity.api.education.service.EducationDashboardService;
import com.manacommunity.api.education.service.EducationHealthService;
import com.manacommunity.api.education.service.EducationHostelTransportService;
import com.manacommunity.api.education.service.EducationLibraryService;
import com.manacommunity.api.education.service.EducationModuleGateService;
import com.manacommunity.api.education.service.EducationProcurementService;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Behavioural verification of the P1 gap services (library fines/reservations, hostel roll call/mess, transport maintenance/fuel/routes,
 * health room, admissions pipeline, procurement and assets) against a real PostgreSQL schema with migrations V615-V638 and V711-V716.
 *
 * <p>Opt-in exactly like {@link EducationP0GapsLiveDbVerificationTest}: {@code EDU_P0_LIVE_DB=true} and {@code DB_PASSWORD}, on a scratch
 * database where {@code app_user} / {@code community} accept minimal inserts.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EducationP1GapsLiveDbVerificationTest {
    static JdbcTemplate jdbc;
    static EducationCampusService campus;
    static EducationLibraryService library;
    static EducationHostelTransportService hostelTransport;
    static EducationHealthService health;
    static EducationAdmissionsPipelineService admissions;
    static EducationProcurementService procurement;

    static long community, institution, branch, book, allocation, vehicle, enquiry, inventoryItem, s1, s2;
    static long adminId, librarianId, wardenId, transportId, nurseId, financeId, teacherId, parentId, otherParentId;
    static UserPrincipal admin, librarian, warden, transport, nurse, finance, teacher, parent, otherParent;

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
        library = new EducationLibraryService(jdbc, access, gate, dashboard);
        campus = new EducationCampusService(jdbc, event -> { });
        ReflectionTestUtils.setField(campus, "dashboard", dashboard);
        ReflectionTestUtils.setField(campus, "library", library);
        hostelTransport = new EducationHostelTransportService(jdbc, access, gate, dashboard);
        health = new EducationHealthService(jdbc, access, gate, dashboard);
        admissions = new EducationAdmissionsPipelineService(jdbc, access, gate);
        procurement = new EducationProcurementService(jdbc, access, gate);
        seed();
    }

    private static long insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", Long.class, args);
    }

    private static long newUser(String prefix) {
        return insert("INSERT INTO manacommunity.app_user(email) VALUES (?)", prefix + "-" + System.nanoTime() + "@p1.test");
    }

    private static UserPrincipal principal(long id) {
        return new UserPrincipal(id, "u" + id + "@p1.test", "x", List.of(new SimpleGrantedAuthority("ROLE_USER")), null, community);
    }

    private static void member(long userId, String role) {
        jdbc.update("INSERT INTO manacommunity.education_institution_members(institution_id,community_id,user_id,role,created_by) VALUES (?,?,?,?,?)", institution, community, userId, role, adminId);
    }

    private static long student(String admission, String name) {
        long id = insert("INSERT INTO manacommunity.education_students(institution_id,community_id,branch_id,admission_number,given_name,admission_date,status,created_by) VALUES (?,?,?,?,?,CURRENT_DATE,'ADMITTED',?)",
                institution, community, branch, admission, name, adminId);
        return id;
    }

    private static void seed() {
        community = jdbc.queryForObject("INSERT INTO manacommunity.community DEFAULT VALUES RETURNING id", Long.class);
        adminId = newUser("admin");
        librarianId = newUser("lib");
        wardenId = newUser("warden");
        transportId = newUser("transport");
        nurseId = newUser("nurse");
        financeId = newUser("finance");
        teacherId = newUser("teacher");
        parentId = newUser("parent");
        otherParentId = newUser("other");
        institution = insert("INSERT INTO manacommunity.education_institutions(community_id,name,code,institution_type,contact_name,contact_email,created_by) VALUES (?,?,?,?,?,?,?)",
                community, "P1 School", "P1" + System.nanoTime(), "SCHOOL", "Contact", "c@p1.test", adminId);
        // the existing library/hostel/transport service only works for a verified institution
        jdbc.update("UPDATE manacommunity.education_institutions SET status='VERIFIED' WHERE id=?", institution);
        member(adminId, "ADMIN");
        member(librarianId, "LIBRARIAN");
        member(wardenId, "WARDEN");
        member(transportId, "TRANSPORT_MANAGER");
        member(nurseId, "STAFF");
        member(financeId, "FINANCE_OFFICER");
        member(teacherId, "TEACHER");
        admin = principal(adminId);
        librarian = principal(librarianId);
        warden = principal(wardenId);
        transport = principal(transportId);
        nurse = principal(nurseId);
        finance = principal(financeId);
        teacher = principal(teacherId);
        parent = principal(parentId);
        otherParent = principal(otherParentId);
        branch = insert("INSERT INTO manacommunity.education_branches(institution_id,community_id,code,name,created_by) VALUES (?,?,?,?,?)", institution, community, "MAIN", "Main", adminId);
        s1 = student("P1A", "Asha");
        s2 = student("P1B", "Bala");
        jdbc.update("INSERT INTO manacommunity.education_student_guardians(institution_id,community_id,student_id,guardian_user_id,relationship,status,portal_access,created_by) VALUES (?,?,?,?,?,'ACTIVE',TRUE,?)",
                institution, community, s1, parentId, "MOTHER", adminId);
        book = insert("INSERT INTO manacommunity.education_library_books(institution_id,community_id,title,copies_total,copies_available,created_by) VALUES (?,?,?,1,1,?)", institution, community, "Malgudi Days", adminId);
        long room = insert("INSERT INTO manacommunity.education_hostel_rooms(institution_id,community_id,branch_id,building,room_number,capacity) VALUES (?,?,?,?,?,2)", institution, community, branch, "Block A", "101");
        allocation = insert("INSERT INTO manacommunity.education_hostel_allocations(institution_id,community_id,room_id,student_id,allocated_by) VALUES (?,?,?,?,?)", institution, community, room, s1, adminId);
        long route = insert("INSERT INTO manacommunity.education_transport_routes(institution_id,community_id,branch_id,code,name,created_by) VALUES (?,?,?,?,?,?)", institution, community, branch, "R1", "North loop", adminId);
        vehicle = insert("INSERT INTO manacommunity.education_transport_vehicles(institution_id,community_id,route_id,registration_number,capacity,created_by) VALUES (?,?,?,?,2,?)", institution, community, route, "KA01AB1234", adminId);
        for (long s : new long[]{s1, s2}) {
            jdbc.update("INSERT INTO manacommunity.education_transport_assignments(institution_id,community_id,route_id,student_id,stop_name,assigned_by) VALUES (?,?,?,?,?,?)", institution, community, route, s, "Market", adminId);
        }
        enquiry = insert("INSERT INTO manacommunity.education_admission_enquiries(institution_id,community_id,branch_id,enquiry_code,applicant_name,created_by) VALUES (?,?,?,?,?,?)",
                institution, community, branch, "ENQ-" + System.nanoTime(), "Chitra", adminId);
        inventoryItem = insert("INSERT INTO manacommunity.education_campus_inventory(institution_id,community_id,branch_id,sku,name,created_by) VALUES (?,?,?,?,?,?)", institution, community, branch, "CHALK", "Chalk box", adminId);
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

    @Test
    @Order(1)
    void libraryChargesFinesAndHoldsCopiesForReservations() {
        rejected(() -> library.updateSettings(teacher, institution, Map.of("finePerDay", 2)), "LIBRARIAN");
        library.updateSettings(librarian, institution, Map.of("finePerDay", 2, "graceDays", 1, "reservationHoldDays", 3));
        assertThat(library.settings(teacher, institution)).containsEntry("grace_days", 1);

        // while a copy is on the shelf there is nothing to reserve
        rejected(() -> library.reserve(librarian, institution, book, Map.of("studentId", s2)), "available now");
        Map<String, Object> loan = campus.issueBook(librarian, institution, book, s1, Map.of("dueOn", LocalDate.now().minusDays(5).toString()));
        // the only copy is out now (copies_available = 0), so a reservation is allowed
        Map<String, Object> reservation = library.reserve(librarian, institution, book, Map.of("studentId", s2));
        assertThat(reservation.get("status")).isEqualTo("QUEUED");
        rejected(() -> library.reserve(librarian, institution, book, Map.of("studentId", s2)), "already has an active reservation");
        rejected(() -> library.reserve(otherParent, institution, book, Map.of("studentId", s1)), "librarian or a guardian");
        assertThat(library.overdue(librarian, institution)).hasSize(1);
        assertThat(((BigDecimal) library.overdue(librarian, institution).get(0).get("projected_fine"))).isEqualByComparingTo("8");

        campus.returnBook(librarian, institution, id(loan));
        List<Map<String, Object>> fines = library.fines(librarian, institution, null, null);
        assertThat(fines).hasSize(1);
        assertThat((BigDecimal) fines.get(0).get("amount")).isEqualByComparingTo("8");
        assertThat(((Number) fines.get(0).get("days_overdue")).intValue()).isEqualTo(4);
        assertThat(library.fines(parent, institution, null, null)).hasSize(1);
        assertThat(library.fines(otherParent, institution, null, null)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_notifications WHERE recipient_user_id=? AND notification_type='LIBRARY_FINE'", Integer.class, parentId)).isEqualTo(1);

        // the returned copy is held for the queued reservation (s2); s1 cannot take it
        assertThat(library.reservations(librarian, institution, null, "READY")).hasSize(1);
        rejected(() -> campus.issueBook(librarian, institution, book, s1, Map.of("dueOn", LocalDate.now().plusDays(7).toString())), "on hold");
        Map<String, Object> second = campus.issueBook(librarian, institution, book, s2, Map.of("dueOn", LocalDate.now().plusDays(7).toString()));
        assertThat(jdbc.queryForObject("SELECT status FROM manacommunity.education_library_reservations WHERE id=?", String.class, id(reservation))).isEqualTo("FULFILLED");
        assertThat(id(second)).isPositive();

        long fineId = id(fines.get(0));
        rejected(() -> library.settleFine(librarian, institution, fineId, Map.of("status", "WAIVED")), "administrator");
        assertThat(library.settleFine(librarian, institution, fineId, Map.of("status", "PAID", "note", "Cash")).get("status")).isEqualTo("PAID");
        rejected(() -> library.settleFine(admin, institution, fineId, Map.of("status", "WAIVED")), "already");
    }

    @Test
    @Order(2)
    void hostelRollCallNotifiesOnceAndMessMenuIsRoleScoped() {
        LocalDate today = LocalDate.now();
        List<Map<String, Object>> sheet = hostelTransport.rollCallSheet(warden, institution, today, "NIGHT");
        assertThat(sheet).hasSize(1);
        rejected(() -> hostelTransport.rollCallSheet(teacher, institution, today, "NIGHT"), "WARDEN");
        rejected(() -> hostelTransport.rollCallSheet(warden, institution, today, "AFTERNOON"), "session");

        Map<String, Object> body = Map.of("callDate", today.toString(), "session", "NIGHT", "entries", List.of(Map.of("allocationId", allocation, "status", "ABSENT")));
        assertThat(hostelTransport.markRollCall(warden, institution, body)).containsEntry("absentNotified", 1);
        assertThat(hostelTransport.markRollCall(warden, institution, body)).containsEntry("absentNotified", 0);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_notifications WHERE recipient_user_id=? AND notification_type='HOSTEL_ABSENT'", Integer.class, parentId)).isEqualTo(1);
        rejected(() -> hostelTransport.markRollCall(warden, institution, Map.of("callDate", today.plusDays(1).toString(), "session", "NIGHT", "entries", List.of(Map.of("allocationId", allocation, "status", "PRESENT")))), "future");
        hostelTransport.markRollCall(warden, institution, Map.of("callDate", today.toString(), "session", "NIGHT", "entries", List.of(Map.of("allocationId", allocation, "status", "PRESENT"))));
        assertThat(hostelTransport.rollCallHistory(parent, institution, s1, null)).extracting(r -> r.get("status")).containsExactly("PRESENT");
        rejected(() -> hostelTransport.rollCallHistory(otherParent, institution, s1, null), "guardian");

        hostelTransport.setMessMenu(warden, institution, Map.of("menuDate", today.toString(), "meal", "LUNCH", "items", "Rice, sambar"));
        hostelTransport.setMessMenu(warden, institution, Map.of("menuDate", today.toString(), "meal", "BREAKFAST", "items", "Idli"));
        List<Map<String, Object>> menu = hostelTransport.messMenu(parent, institution, today, null);
        assertThat(menu).extracting(r -> r.get("meal")).containsExactly("BREAKFAST", "LUNCH");
        rejected(() -> hostelTransport.messMenu(otherParent, institution, today, null), "guardian access");
        rejected(() -> hostelTransport.setMessMenu(parent, institution, Map.of("menuDate", today.toString(), "meal", "LUNCH", "items", "x")), "WARDEN");
    }

    @Test
    @Order(3)
    void transportTracksMaintenanceFuelAndRouteUtilisation() {
        rejected(() -> hostelTransport.addMaintenance(nurse, institution, vehicle, Map.of("serviceDate", LocalDate.now().toString())), "TRANSPORT_MANAGER");
        hostelTransport.addMaintenance(transport, institution, vehicle, Map.of("kind", "INSURANCE", "serviceDate", LocalDate.now().minusDays(300).toString(),
                "cost", "12000", "nextDueDate", LocalDate.now().plusDays(10).toString()));
        hostelTransport.addMaintenance(transport, institution, vehicle, Map.of("kind", "SERVICE", "serviceDate", LocalDate.now().toString(), "odometerKm", 50000));
        rejected(() -> hostelTransport.addMaintenance(transport, institution, vehicle, Map.of("serviceDate", LocalDate.now().toString(), "nextDueDate", LocalDate.now().minusDays(1).toString())), "nextDueDate");
        List<Map<String, Object>> due = hostelTransport.maintenanceDue(transport, institution, 30);
        assertThat(due).hasSize(1);
        assertThat(due.get(0)).containsEntry("kind", "INSURANCE");
        assertThat(hostelTransport.maintenance(transport, institution, vehicle)).hasSize(2);

        hostelTransport.addFuel(transport, institution, vehicle, Map.of("fillDate", LocalDate.now().minusDays(10).toString(), "liters", "40", "amount", "4000", "odometerKm", 50000));
        hostelTransport.addFuel(transport, institution, vehicle, Map.of("fillDate", LocalDate.now().minusDays(2).toString(), "liters", "35", "amount", "3500", "odometerKm", 50350));
        rejected(() -> hostelTransport.addFuel(transport, institution, vehicle, Map.of("fillDate", LocalDate.now().toString(), "liters", "0")), "liters");
        Map<String, Object> summary = hostelTransport.fuelSummary(transport, institution, null, null).get(0);
        assertThat((BigDecimal) summary.get("liters")).isEqualByComparingTo("75");
        assertThat((BigDecimal) summary.get("km_per_litre")).isEqualByComparingTo("10");

        Map<String, Object> route = hostelTransport.routeOverview(transport, institution).get(0);
        assertThat(((Number) route.get("capacity")).intValue()).isEqualTo(2);
        assertThat(((Number) route.get("allocated")).intValue()).isEqualTo(2);
        assertThat(route.get("utilisation_percent")).isEqualTo(100.0);
        assertThat(route.get("over_capacity")).isEqualTo(false);
        @SuppressWarnings("unchecked") List<Map<String, Object>> stops = (List<Map<String, Object>>) route.get("stops");
        assertThat(stops.get(0)).containsEntry("stop", "Market");
    }

    @Test
    @Order(4)
    void healthRoomIsStaffOnlyAndNotifiesGuardians() {
        rejected(() -> health.recordVisit(teacher, institution, Map.of("studentId", s1, "reason", "Headache")), "STAFF");
        Map<String, Object> visit = health.recordVisit(nurse, institution, Map.of("studentId", s1, "reason", "Fell in the playground", "isInjury", true, "treatment", "First aid", "outcome", "SENT_HOME"));
        assertThat(visit).containsEntry("parent_notified", true);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_notifications WHERE recipient_user_id=? AND notification_type='NURSE_INJURY'", Integer.class, parentId)).isEqualTo(1);
        health.recordVisit(nurse, institution, Map.of("studentId", s2, "reason", "Headache"));
        assertThat(health.visits(nurse, institution, null, null)).hasSize(2);
        assertThat(health.visits(nurse, institution, null, true)).hasSize(1);
        assertThat(health.visits(parent, institution, null, null)).hasSize(1);
        assertThat(health.visits(otherParent, institution, null, null)).isEmpty();
        rejected(() -> health.recordVisit(nurse, institution, Map.of("studentId", s1, "reason", "x", "visitAt", OffsetDateTime.now().plusDays(1).toString())), "future");

        health.recordCheckup(nurse, institution, Map.of("studentId", s1, "checkupType", "VISION", "checkupDate", LocalDate.now().minusMonths(11).toString(),
                "heightCm", "140.5", "weightKg", "35", "nextDueDate", LocalDate.now().plusDays(7).toString()));
        rejected(() -> health.recordCheckup(nurse, institution, Map.of("studentId", s1, "checkupDate", LocalDate.now().toString(), "heightCm", "900")), "realistic");
        assertThat(health.checkupsDue(nurse, institution, 30)).hasSize(1);
        rejected(() -> health.checkupsDue(parent, institution, 30), "STAFF");
        assertThat(health.checkups(parent, institution, null)).hasSize(1);
    }

    @Test
    @Order(5)
    void admissionsPipelineFlagsPendingDocumentsAndOverdueFollowups() {
        rejected(() -> admissions.scheduleTest(teacher, institution, enquiry, Map.of("kind", "INTERVIEW", "scheduledAt", OffsetDateTime.now().plusDays(2).toString())), "administrator");
        Map<String, Object> test = admissions.scheduleTest(admin, institution, enquiry, Map.of("kind", "ENTRANCE_TEST", "scheduledAt", OffsetDateTime.now().plusDays(2).toString(), "maxScore", 50, "venue", "Hall 1"));
        rejected(() -> admissions.scheduleTest(admin, institution, enquiry, Map.of("kind", "VIVA", "scheduledAt", OffsetDateTime.now().plusDays(2).toString())), "kind");
        long testId = id(test);
        rejected(() -> admissions.recordTestOutcome(admin, institution, testId, Map.of("status", "COMPLETED")), "score or a result");
        rejected(() -> admissions.recordTestOutcome(admin, institution, testId, Map.of("status", "COMPLETED", "score", 60)), "maximum");
        assertThat(admissions.pipeline(admin, institution, false).get(0).get("next_test_at")).isNotNull();
        assertThat(admissions.recordTestOutcome(admin, institution, testId, Map.of("status", "COMPLETED", "score", 42, "result", "PASS")).get("result")).isEqualTo("PASS");
        rejected(() -> admissions.recordTestOutcome(admin, institution, testId, Map.of("status", "NO_SHOW")), "scheduled");

        admissions.setDocument(admin, institution, enquiry, Map.of("docType", "birth certificate"));
        admissions.setDocument(admin, institution, enquiry, Map.of("docType", "transfer certificate", "status", "RECEIVED"));
        rejected(() -> admissions.setDocument(admin, institution, enquiry, Map.of("docType", "x", "status", "REJECTED")), "note is required");
        Map<String, Object> row = admissions.pipeline(admin, institution, true).get(0);
        assertThat(((Number) row.get("pending_documents")).intValue()).isEqualTo(1);
        assertThat(row.get("latest_result")).isEqualTo("PASS");

        Map<String, Object> fu = admissions.addFollowup(admin, institution, enquiry, Map.of("dueOn", LocalDate.now().minusDays(2).toString(), "note", "Call guardian"));
        assertThat(admissions.pipeline(admin, institution, false).get(0)).containsEntry("follow_up_overdue", true);
        admissions.completeFollowup(admin, institution, id(fu));
        assertThat(jdbc.queryForObject("SELECT follow_up_on FROM manacommunity.education_admission_enquiries WHERE id=?", java.sql.Date.class, enquiry)).isNull();
        admissions.setDocument(admin, institution, enquiry, Map.of("docType", "birth certificate", "status", "VERIFIED"));
        assertThat(admissions.pipeline(admin, institution, true)).isEmpty();
    }

    @Test
    @Order(6)
    void procurementRunsThroughApprovalReceiptAndAssetMaintenance() {
        rejected(() -> procurement.createVendor(teacher, institution, Map.of("name", "Acme")), "FINANCE_OFFICER");
        Map<String, Object> vendor = procurement.createVendor(finance, institution, Map.of("name", "Acme Stationers", "gstNumber", "29ABCDE1234F1Z5"));
        rejected(() -> procurement.createVendor(finance, institution, Map.of("name", "Acme Stationers")), "already exists");

        Map<String, Object> req = procurement.createRequest(teacher, institution, Map.of("title", "Chalk for term 2", "lines",
                List.of(Map.of("description", "Chalk boxes", "inventoryItemId", inventoryItem, "quantity", 10, "unitPrice", 5))));
        long reqId = id(req);
        assertThat((BigDecimal) req.get("total_estimate")).isEqualByComparingTo("50");
        assertThat(String.valueOf(req.get("request_no"))).startsWith("PR-");
        rejected(() -> procurement.createRequest(teacher, institution, Map.of("title", "Empty", "lines", List.of())), "line");
        rejected(() -> procurement.decide(admin, institution, reqId, Map.of("decision", "APPROVED")), "submitted");
        rejected(() -> procurement.submit(admin, institution, reqId), "requester");
        procurement.submit(teacher, institution, reqId);
        rejected(() -> procurement.decide(teacher, institution, reqId, Map.of("decision", "APPROVED")), "administrator");
        rejected(() -> procurement.decide(admin, institution, reqId, Map.of("decision", "REJECTED")), "note is required");
        assertThat(procurement.decide(admin, institution, reqId, Map.of("decision", "APPROVED")).get("status")).isEqualTo("APPROVED");

        rejected(() -> procurement.markOrdered(finance, institution, reqId, Map.of()), "vendor is required");
        assertThat(procurement.markOrdered(finance, institution, reqId, Map.of("vendorId", id(vendor))).get("status")).isEqualTo("ORDERED");
        @SuppressWarnings("unchecked") long lineId = ((Number) ((List<Map<String, Object>>) procurement.request(finance, institution, reqId).get("lines")).get(0).get("id")).longValue();
        rejected(() -> procurement.receive(nurse, institution, reqId, Map.of("lines", List.of(Map.of("lineId", lineId, "quantity", 11)))), "exceeds");
        Map<String, Object> partial = procurement.receive(nurse, institution, reqId, Map.of("lines", List.of(Map.of("lineId", lineId, "quantity", 4))));
        assertThat(partial.get("status")).isEqualTo("ORDERED");
        assertThat((BigDecimal) jdbc.queryForObject("SELECT quantity FROM manacommunity.education_campus_inventory WHERE id=?", BigDecimal.class, inventoryItem)).isEqualByComparingTo("4");
        assertThat(procurement.receive(nurse, institution, reqId, Map.of("lines", List.of(Map.of("lineId", lineId, "quantity", 6)))).get("status")).isEqualTo("RECEIVED");
        assertThat((BigDecimal) jdbc.queryForObject("SELECT quantity FROM manacommunity.education_campus_inventory WHERE id=?", BigDecimal.class, inventoryItem)).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_inventory_movements WHERE item_id=? AND movement_type='RECEIPT'", Integer.class, inventoryItem)).isEqualTo(2);
        rejected(() -> procurement.cancel(teacher, institution, reqId), "cannot be cancelled");
        assertThat(procurement.requests(teacher, institution, null)).hasSize(1);
        assertThat(procurement.requests(nurse, institution, null)).isEmpty();

        // admin raising and approving their own request is blocked by segregation of duties
        Map<String, Object> own = procurement.createRequest(admin, institution, Map.of("title", "Own", "lines", List.of(Map.of("description", "Pens", "quantity", 1))));
        procurement.submit(admin, institution, id(own));
        rejected(() -> procurement.decide(admin, institution, id(own), Map.of("decision", "APPROVED")), "raised it");

        Map<String, Object> asset = procurement.createAsset(nurse, institution, Map.of("assetTag", "lap-001", "name", "Projector", "category", "AV", "purchaseCost", "45000", "vendorId", id(vendor)));
        assertThat(asset).containsEntry("asset_tag", "LAP-001");
        rejected(() -> procurement.createAsset(nurse, institution, Map.of("assetTag", "LAP-001", "name", "Dup")), "already exists");
        rejected(() -> procurement.createAsset(teacher, institution, Map.of("assetTag", "T-1", "name", "x")), "STAFF");
        Map<String, Object> maint = procurement.scheduleMaintenance(nurse, institution, id(asset), Map.of("kind", "REPAIR", "scheduledOn", LocalDate.now().toString(), "startNow", true));
        assertThat(procurement.assets(nurse, institution, "UNDER_MAINTENANCE")).hasSize(1);
        assertThat(procurement.maintenance(nurse, institution, null, true)).hasSize(1);
        procurement.completeMaintenance(nurse, institution, id(maint), Map.of("cost", "1200"));
        assertThat(procurement.assets(nurse, institution, "IN_USE")).hasSize(1);
        procurement.updateAsset(nurse, institution, id(asset), Map.of("status", "RETIRED"));
        rejected(() -> procurement.updateAsset(nurse, institution, id(asset), Map.of("status", "IN_USE")), "retired");
        rejected(() -> procurement.scheduleMaintenance(nurse, institution, id(asset), Map.of("scheduledOn", LocalDate.now().toString())), "retired");
    }
}
