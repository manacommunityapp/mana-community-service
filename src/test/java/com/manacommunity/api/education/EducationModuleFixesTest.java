package com.manacommunity.api.education;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.education.service.*;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.media.repository.MediaRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EducationModuleFixesTest {

    @Mock private JdbcTemplate jdbc;
    @Mock private CommunityRepository communities;
    @Mock private AppUserRepository users;
    @Mock private MediaRepository media;
    @Mock private EducationDashboardService dashboard;
    @Mock private ApplicationEventPublisher events;
    @Mock private CommunityWalletService walletService;
    @Mock private RazorpayProperties razorpayProperties;

    private UserPrincipal actor(long userId, long communityId) {
        return new UserPrincipal(
                userId,
                "user@mana.local",
                "secret",
                List.of(new SimpleGrantedAuthority("ROLE_USER")),
                null,
                communityId
        );
    }

    @Test
    void onboardAcceptsCollegeAndRejectsApartmentCommunity() {
        EducationAdminService service = new EducationAdminService(jdbc, communities, users, media);
        UserPrincipal principal = actor(10L, 1L);

        Community apartment = new Community();
        apartment.setId(1L);
        apartment.setType("APARTMENT");
        when(communities.findById(1L)).thenReturn(Optional.of(apartment));

        Map<String, Object> payload = Map.of(
                "name", "Mana Engineering College",
                "code", "MEC",
                "contactName", "Principal",
                "contactEmail", "principal@mec.edu"
        );

        assertThatThrownBy(() -> service.onboard(principal, payload))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        Community college = new Community();
        college.setId(1L);
        college.setType("COLLEGE");
        when(communities.findById(1L)).thenReturn(Optional.of(college));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_institutions"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(99L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_institutions WHERE id=?"), eq(99L), eq(1L)))
                .thenReturn(Map.of("id", 99L, "name", "Mana Engineering College"));
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(99L), eq(1L), eq(10L)))
                .thenReturn("OWNER");

        Map<String, Object> created = service.onboard(principal, payload);
        assertThat(created.get("id")).isEqualTo(99L);
    }

    @Test
    void recordAttendanceResolvesActiveEnrollmentAndUsesPartialUniqueIndex() {
        EducationStudentService service = new EducationStudentService(jdbc, users, media, dashboard);
        UserPrincipal principal = actor(20L, 2L);

        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(5L), eq(2L), eq(20L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForList(contains("FROM manacommunity.education_student_enrollments"), eq(5L), eq(2L), eq(7L)))
                .thenReturn(List.of(Map.of(
                        "id", 33L,
                        "section_id", 11L,
                        "academic_year_id", 4L,
                        "enrolled_on", Date.valueOf(LocalDate.now().minusDays(10))
                )));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_attendance_records"), eq(Long.class),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(501L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_attendance_records WHERE id=?"), eq(501L), eq(2L)))
                .thenReturn(Map.of("id", 501L, "status", "PRESENT"));

        Map<String, Object> result = service.recordAttendance(principal, 5L, 7L, Map.of("status", "PRESENT"));

        assertThat(result.get("status")).isEqualTo("PRESENT");
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(sqlCaptor.capture(), eq(Long.class), any(), any(), any(), eq(33L), any(), any(), any(), eq("PRESENT"), any(), eq(20L));
        assertThat(sqlCaptor.getValue()).contains("ON CONFLICT (student_id,attendance_date) WHERE timetable_entry_id IS NULL DO UPDATE");
    }

    @Test
    void finalizeRefundSyncsSharedFinanceInvoice() {
        EducationFinanceService service = new EducationFinanceService(
                jdbc, events, new ObjectMapper(), dashboard, walletService, razorpayProperties);
        UserPrincipal principal = actor(30L, 3L);

        when(jdbc.queryForObject(contains("SELECT status FROM manacommunity.education_institutions"), eq(String.class), eq(8L), eq(3L)))
                .thenReturn("VERIFIED");
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(8L), eq(3L), eq(30L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForMap(contains("FROM manacommunity.education_fee_refunds WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE"), eq(12L), eq(8L), eq(3L)))
                .thenReturn(Map.of("id", 12L, "fee_invoice_id", 44L, "amount", new BigDecimal("500.00"), "status", "APPROVED"));
        when(jdbc.queryForList(contains("FROM manacommunity.education_fee_payments"), eq(44L), eq(3L), eq(new BigDecimal("500.00"))))
                .thenReturn(List.of());
        when(jdbc.queryForMap(contains("SELECT invoice_id,net_amount,status FROM manacommunity.education_fee_invoices"), eq(44L), eq(3L)))
                .thenReturn(Map.of("invoice_id", 88L, "net_amount", new BigDecimal("0.00"), "status", "REFUNDED"));
        when(jdbc.queryForMap(contains("SELECT * FROM manacommunity.education_fee_refunds WHERE id=?"), eq(12L)))
                .thenReturn(Map.of("id", 12L, "status", "PAID"));

        Map<String, Object> result = service.reviewRefund(principal, 8L, 12L, Map.of("decision", "PAY", "paymentReference", "REF-1"));

        assertThat(result.get("status")).isEqualTo("PAID");
        verify(jdbc).update(contains("UPDATE finance_invoice SET grand_total=?,status=?,updated_at=NOW() WHERE id=? AND community_id=?"),
                eq(new BigDecimal("0.00")), eq("REFUNDED"), eq(88L), eq(3L));
        verify(events).publishEvent(any(EducationLedgerPostingEvent.class));
    }

    @Test
    void refundOfAnOnlinePaymentWaitsWhileProviderRefundsAreOff() {
        EducationFinanceService service = new EducationFinanceService(
                jdbc, events, new ObjectMapper(), dashboard, walletService, razorpayProperties);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "gatewayRefundsEnabled", false);
        when(jdbc.queryForObject(contains("SELECT status FROM manacommunity.education_institutions"), eq(String.class), eq(8L), eq(3L)))
                .thenReturn("VERIFIED");
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(8L), eq(3L), eq(30L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForMap(contains("FROM manacommunity.education_fee_refunds WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE"), eq(12L), eq(8L), eq(3L)))
                .thenReturn(Map.of("id", 12L, "fee_invoice_id", 44L, "amount", new BigDecimal("500.00"), "status", "APPROVED"));
        when(jdbc.queryForList(contains("FROM manacommunity.education_fee_payments"), eq(44L), eq(3L), eq(new BigDecimal("500.00"))))
                .thenReturn(List.of(Map.of("gateway_payment_id", "pay_1")));

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        service.reviewRefund(actor(30L, 3L), 8L, 12L, Map.of("decision", "PAY")))
                .hasMessageContaining("not switched on yet");
        verify(jdbc, org.mockito.Mockito.never()).update(contains("education_fee_refunds SET status"), any(), any(), any());
        verify(events, org.mockito.Mockito.never()).publishEvent(any(EducationLedgerPostingEvent.class));
    }

    @Test
    void ingestDeviceEventRejectsBadSecretAndSetsRlsContextOnValidEvent() throws Exception {
        EducationCampusService service = new EducationCampusService(jdbc, events);
        String rawSecret = "device-secret-123";
        String secretHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(rawSecret.getBytes(StandardCharsets.UTF_8)));

        when(jdbc.queryForMap(contains("FROM manacommunity.education_campus_devices"), eq(9L), eq("GATE-1")))
                .thenReturn(Map.of(
                        "id", 71L,
                        "institution_id", 9L,
                        "community_id", 4L,
                        "integration_type", "RFID",
                        "secret_hash", secretHash
                ));

        assertThatThrownBy(() -> service.ingestDeviceEvent(9L, "GATE-1", "wrong-secret", Map.of()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));

        String cardHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest("CARD-99".getBytes(StandardCharsets.UTF_8)));
        when(jdbc.queryForObject(contains("SELECT set_config('app.current_community_id', ?, true)"), eq(String.class), eq("4")))
                .thenReturn("4");
        when(jdbc.queryForObject(contains("FROM manacommunity.education_institutions"), eq(Integer.class), eq(9L), eq(4L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_student_device_credentials"), eq(9L), eq(4L), eq(cardHash), eq("RFID")))
                .thenReturn(Map.of("student_id", 15L));
        when(jdbc.update(contains("INSERT INTO manacommunity.education_device_attendance_events"), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_device_attendance_events WHERE device_id=?"), eq(71L), eq("EVT-1")))
                .thenReturn(Map.of("id", 300L, "event_type", "IN"));
        when(jdbc.queryForList(contains("FROM manacommunity.education_student_enrollments"), eq(15L), eq(9L), eq(4L)))
                .thenReturn(List.of());

        Map<String, Object> saved = service.ingestDeviceEvent(9L, "GATE-1", rawSecret, Map.of(
                "method", "RFID",
                "credential", "CARD-99",
                "eventReference", "EVT-1",
                "eventType", "IN",
                "occurredAt", "2026-12-02T09:00:00Z"
        ));

        assertThat(saved.get("id")).isEqualTo(300L);
        verify(jdbc).queryForObject(contains("set_config('app.current_community_id'"), eq(String.class), eq("4"));
    }

    @Test
    void parentGroupsQueryIncludesInstitutionMembersAndCrossCommunityHelpersUsed() {
        EducationParentCommunityService groupService = new EducationParentCommunityService(jdbc);
        EducationCareerService careerService = new EducationCareerService(jdbc, media);
        EducationEcosystemService ecosystemService = new EducationEcosystemService(jdbc);
        UserPrincipal principal = actor(40L, 6L);

        when(jdbc.queryForList(anyString(), eq(40L), eq(12L), eq(6L), eq(40L), eq(40L))).thenReturn(List.of());
        groupService.groups(principal, 12L);
        ArgumentCaptor<String> groupSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(groupSql.capture(), eq(40L), eq(12L), eq(6L), eq(40L), eq(40L));
        assertThat(groupSql.getValue()).contains("education_institution_members");

        when(jdbc.queryForList(contains("education_public_alumni_network"))).thenReturn(List.of());
        careerService.network(principal);
        verify(jdbc).queryForList(contains("manacommunity.education_public_alumni_network()"));

        when(jdbc.queryForList(contains("education_verified_institution_name"))).thenReturn(List.of());
        ecosystemService.listings(principal, null);
        verify(jdbc).queryForList(contains("manacommunity.education_verified_institution_name(l.institution_id)"));
    }

    @Test
    void clientConsumedEducationRoutesExistAndSecurityPermitsDeviceEvents() throws Exception {
        String securitySource = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/java/com/manacommunity/api/config/SecurityConfig.java"));
        assertThat(securitySource).contains("/api/education/institutions/*/campus/device-events").contains("permitAll()");

        Set<String> routes = new HashSet<>();
        for (Class<?> ctrl : List.of(
                com.manacommunity.api.education.controller.EducationAdminController.class,
                com.manacommunity.api.education.controller.EducationStudentController.class,
                com.manacommunity.api.education.controller.EducationAcademicOperationsController.class,
                com.manacommunity.api.education.controller.EducationFinanceController.class,
                com.manacommunity.api.education.controller.EducationCampusController.class,
                com.manacommunity.api.education.controller.EducationDashboardController.class
        )) {
            org.springframework.web.bind.annotation.RequestMapping rm = ctrl.getAnnotation(org.springframework.web.bind.annotation.RequestMapping.class);
            String base = rm != null && rm.value().length > 0 ? rm.value()[0] : "";
            for (java.lang.reflect.Method m : ctrl.getDeclaredMethods()) {
                for (String http : List.of("GET", "POST", "PUT", "PATCH", "DELETE")) {
                    String[] subs = switch (http) {
                        case "GET" -> m.getAnnotation(org.springframework.web.bind.annotation.GetMapping.class) != null ? m.getAnnotation(org.springframework.web.bind.annotation.GetMapping.class).value() : null;
                        case "POST" -> m.getAnnotation(org.springframework.web.bind.annotation.PostMapping.class) != null ? m.getAnnotation(org.springframework.web.bind.annotation.PostMapping.class).value() : null;
                        case "PUT" -> m.getAnnotation(org.springframework.web.bind.annotation.PutMapping.class) != null ? m.getAnnotation(org.springframework.web.bind.annotation.PutMapping.class).value() : null;
                        case "PATCH" -> m.getAnnotation(org.springframework.web.bind.annotation.PatchMapping.class) != null ? m.getAnnotation(org.springframework.web.bind.annotation.PatchMapping.class).value() : null;
                        default -> m.getAnnotation(org.springframework.web.bind.annotation.DeleteMapping.class) != null ? m.getAnnotation(org.springframework.web.bind.annotation.DeleteMapping.class).value() : null;
                    };
                    if (subs == null) continue;
                    for (String sub : (subs.length == 0 ? new String[]{""} : subs)) {
                        routes.add(http + " " + (base + "/" + sub).replaceAll("\\{[^}]+\\}", "{}").replaceAll("/+", "/"));
                    }
                }
            }
        }
        assertThat(routes).contains(
                "GET /api/education/institutions",
                "POST /api/education/institutions",
                "POST /api/education/institutions/{}/students/{}/admit",
                "POST /api/education/institutions/{}/students/{}/attendance",
                "GET /api/education/institutions/{}/sections/{}/timetable",
                "GET /api/education/institutions/{}/finance/reports/summary",
                "GET /api/education/institutions/{}/finance/dues",
                "GET /api/education/parents/me/dashboard",
                "GET /api/education/students/me/dashboard",
                "GET /api/education/notifications/me",
                "POST /api/education/notifications/{}/read",
                "POST /api/education/institutions/{}/campus/device-events",
                "GET /api/education/subscription-plans",
                "PUT /api/education/institutions/{}/subscription",
                "POST /api/education/institutions/{}/quizzes",
                "POST /api/education/institutions/{}/quizzes/{}/students/{}/attempts",
                "GET /api/education/institutions/{}/finance/fee-structures",
                "POST /api/education/institutions/{}/finance/scholarships/programs"
        );
    }

    @Test
    void quizAutoGradingComputesScoreAndPassingGradeForCorrectAnswers() {
        EducationAcademicOperationsService service = new EducationAcademicOperationsService(jdbc, new ObjectMapper(), media);
        UserPrincipal studentGuardian = actor(55L, 7L);

        when(jdbc.queryForMap(contains("FROM manacommunity.education_quizzes"), eq(10L), eq(3L), eq(7L)))
                .thenReturn(Map.of("id", 10L, "section_id", 2L, "academic_year_id", 1L, "passing_percent", new BigDecimal("50")));
        when(jdbc.queryForObject(contains("FROM manacommunity.education_student_guardians"), eq(Integer.class), eq(8L), eq(7L), eq(55L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_student_enrollments"), eq(8L), eq(3L), eq(7L), eq(2L), eq(1L)))
                .thenReturn(Map.of("id", 101L));
        when(jdbc.queryForList(contains("FROM manacommunity.education_quiz_questions"), eq(10L), eq(7L)))
                .thenReturn(List.of(
                        Map.of("question_id", 1L, "marks", new BigDecimal("2"), "question_type", "MULTIPLE_CHOICE", "answer_key", "B"),
                        Map.of("question_id", 2L, "marks", new BigDecimal("2"), "question_type", "TRUE_FALSE", "answer_key", "TRUE")
                ));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_quiz_attempts"), eq(Long.class),
                eq(10L), eq(3L), eq(7L), eq(8L), eq(55L), anyString(), eq(2.0), eq(4.0), eq(true)))
                .thenReturn(901L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_quiz_attempts WHERE id=?"), eq(901L), eq(7L)))
                .thenReturn(Map.of("id", 901L, "score", new BigDecimal("2.00"), "max_score", new BigDecimal("4.00"), "passed", true));

        Map<String, Object> attempt = service.submitQuizAttempt(studentGuardian, 3L, 10L, 8L,
                Map.of("answers", Map.of("1", "b", "2", "FALSE")));
        assertThat(attempt.get("passed")).isEqualTo(true);
    }

    @Test
    void scholarshipAwardForSameInstitutionCreditsFeeAwardAutomatically() {
        EducationFinanceService service = new EducationFinanceService(jdbc, events, new ObjectMapper(), dashboard, walletService, razorpayProperties);
        UserPrincipal admin = actor(12L, 4L);

        when(jdbc.queryForObject(contains("SELECT status FROM manacommunity.education_institutions"), eq(String.class), eq(9L), eq(4L)))
                .thenReturn("VERIFIED");
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(9L), eq(4L), eq(12L)))
                .thenReturn("ADMIN");
        Map<String, Object> appRow = new HashMap<>();
        appRow.put("id", 77L);
        appRow.put("student_id", 21L);
        appRow.put("applicant_community_id", 4L);
        appRow.put("academic_year_id", 5L);
        appRow.put("award_type", "SCHOLARSHIP");
        appRow.put("program_name", "Merit Aid");
        appRow.put("amount", new BigDecimal("2500.00"));
        appRow.put("percentage", null);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_scholarship_applications a JOIN"), eq(77L), eq(9L), eq(4L)))
                .thenReturn(appRow);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_students WHERE id=?"), eq(Integer.class), eq(21L), eq(9L), eq(4L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_scholarship_applications WHERE id=?"), eq(77L)))
                .thenReturn(Map.of("id", 77L, "status", "AWARDED"));

        Map<String, Object> reviewed = service.reviewScholarshipApplication(admin, 9L, 77L, Map.of("status", "AWARDED"));
        assertThat(reviewed.get("status")).isEqualTo("AWARDED");
        verify(jdbc).update(contains("INSERT INTO manacommunity.education_student_fee_awards"),
                eq(9L), eq(4L), eq(21L), eq(5L), eq("SCHOLARSHIP"), eq("Scholarship: Merit Aid"), eq(new BigDecimal("2500.00")), isNull(), eq(12L), eq(12L));
    }

    @Test
    void subscriptionRejectsDowngradeWhenActiveStudentsExceedPlanQuota() {
        EducationAdminService service = new EducationAdminService(jdbc, communities, users, media);
        UserPrincipal admin = actor(15L, 8L);

        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(8L), eq(15L)))
                .thenReturn("OWNER");
        when(jdbc.queryForMap(contains("FROM manacommunity.education_subscription_plans WHERE code=?"), eq("FREE_PILOT")))
                .thenReturn(Map.of("code", "FREE_PILOT", "max_students", 150, "max_branches", 1, "monthly_price", BigDecimal.ZERO, "annual_price", BigDecimal.ZERO));
        when(jdbc.queryForObject(contains("FROM manacommunity.education_students"), eq(Integer.class), eq(3L), eq(8L)))
                .thenReturn(220);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_branches"), eq(Integer.class), eq(3L), eq(8L)))
                .thenReturn(1);

        assertThatThrownBy(() -> service.updateSubscription(admin, 3L, Map.of("planCode", "FREE_PILOT", "billingCycle", "MONTHLY")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void pickupOtpVerifiesValidHashAndRejectsExpiredOrMismatchedOtp() {
        EducationStudentService service = new EducationStudentService(jdbc, users, media, dashboard);
        UserPrincipal guardian = actor(30L, 4L);
        UserPrincipal staff = actor(31L, 4L);

        when(jdbc.queryForMap(contains("FROM manacommunity.education_students"), eq(7L), eq(2L), eq(4L)))
                .thenReturn(Map.of("id", 7L));
        when(jdbc.queryForObject(contains("pickup_authorized=true"), eq(Integer.class), eq(2L), eq(4L), eq(7L), eq(30L)))
                .thenReturn(1);
        Map<String, Object> issued = service.issuePickupOtp(guardian, 2L, 7L);
        String otp = String.valueOf(issued.get("otp"));
        assertThat(otp).hasSize(6);

        when(jdbc.queryForObject(contains("education_institution_members"), eq(Integer.class), eq(2L), eq(4L), eq(31L)))
                .thenReturn(1);
        when(jdbc.update(contains("UPDATE manacommunity.education_pickup_verifications SET status='VERIFIED'"),
                eq(31L), eq(2L), eq(4L), eq(7L), anyString()))
                .thenReturn(1);

        Map<String, Object> verified = service.verifyPickupOtp(staff, 2L, 7L, Map.of("otp", otp));
        assertThat(verified.get("verified")).isEqualTo(true);

        when(jdbc.update(contains("UPDATE manacommunity.education_pickup_verifications SET status='VERIFIED'"),
                eq(31L), eq(2L), eq(4L), eq(7L), anyString()))
                .thenReturn(0);
        assertThatThrownBy(() -> service.verifyPickupOtp(staff, 2L, 7L, Map.of("otp", "000000")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void reevaluationCompletionUpdatesOriginalExamMark() {
        EducationAcademicOperationsService service = new EducationAcademicOperationsService(jdbc, new ObjectMapper(), media);
        UserPrincipal admin = actor(12L, 4L);

        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(12L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForMap(contains("FROM manacommunity.education_exam_reevaluations WHERE id=?"), eq(88L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 88L, "mark_id", 41L, "request_type", "REVALUATION"));
        when(jdbc.queryForMap(contains("FROM manacommunity.education_exam_reevaluations WHERE id=? AND community_id=?"), eq(88L), eq(4L)))
                .thenReturn(Map.of("id", 88L, "status", "COMPLETED", "updated_score", 92.5));

        Map<String, Object> result = service.reviewReevaluation(admin, 3L, 88L, Map.of("status", "COMPLETED", "updatedScore", 92.5));
        assertThat(result.get("status")).isEqualTo("COMPLETED");
        verify(jdbc).update(contains("UPDATE manacommunity.education_exam_marks SET score=?"),
                eq(92.5), eq("REVALUATION"), eq(12L), eq(41L), eq(4L));
    }

    @Test
    void pdfRendererProducesValidPdfHeaderAndTrailer() {
        byte[] bytes = EducationPdfRenderer.renderDocument(
                "OFFICIAL FEE RECEIPT",
                "Mana High School",
                List.of("Invoice: EDU/1/99", "Student: Aarav Sharma", "Amount Paid: INR 5000.00"),
                "Verified Receipt");
        String pdfText = new String(bytes, StandardCharsets.US_ASCII);
        assertThat(pdfText).startsWith("%PDF-1.4\n");
        assertThat(pdfText).contains("/Type /Catalog");
        assertThat(pdfText).contains("xref");
        assertThat(pdfText).endsWith("%%EOF\n");
    }

    @Test
    void draftMcqsGeneratesSyllabusTemplateWhenAiUnavailableAndAutoSaves() {
        EducationAcademicOperationsService service = new EducationAcademicOperationsService(jdbc, new ObjectMapper(), media);
        UserPrincipal admin = actor(12L, 4L);

        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(12L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForMap(contains("FROM manacommunity.education_courses"), eq(8L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 8L, "name", "Physics", "code", "PHY101"));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_question_bank"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(101L, 102L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_question_bank"), anyLong(), eq(4L)))
                .thenReturn(Map.of("id", 101L), Map.of("id", 102L));

        Map<String, Object> result = service.draftMcqs(admin, 3L, 8L, Map.of(
                "topic", "Laws of Motion",
                "difficulty", "MEDIUM",
                "count", 2,
                "autoSave", true
        ));
        assertThat(result.get("generationMode")).isEqualTo("SYLLABUS_TEMPLATE_DRAFT");
        assertThat((List<?>) result.get("drafts")).hasSize(2);
        assertThat((List<?>) result.get("savedQuestionIds")).hasSize(2);
    }

    @Test
    void substitutionCandidatesValidateDayOfWeekRange() {
        EducationAdminService service = new EducationAdminService(jdbc, communities, users, media);
        UserPrincipal admin = actor(12L, 4L);
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(12L)))
                .thenReturn("ADMIN");
        assertThatThrownBy(() -> service.substitutionCandidates(admin, 3L, 9, "09:00:00", "10:00:00", LocalDate.of(2026, 12, 3), null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void bridgeLinksExistingManaSportsTournamentAndCommunityEventCleanly() {
        EducationEcosystemService service = new EducationEcosystemService(jdbc);
        UserPrincipal admin = actor(12L, 4L);

        when(jdbc.queryForObject(contains("FROM manacommunity.education_institution_members m JOIN manacommunity.education_institutions"), eq(Integer.class), eq(3L), eq(4L), eq(12L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("SELECT role FROM manacommunity.education_institution_members"), eq(3L), eq(4L), eq(12L)))
                .thenReturn(Map.of("role", "ADMIN"));

        when(jdbc.queryForMap(contains("FROM manacommunity.sports_tournament WHERE id=?"), eq(55L), eq(4L)))
                .thenReturn(Map.of("id", 55L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_sports_tournament_links"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(201L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_sports_tournament_links WHERE id=?"), eq(201L)))
                .thenReturn(Map.of("id", 201L, "sports_tournament_id", 55L, "division", "INTER_SCHOOL"));

        Map<String, Object> sportBridge = service.linkOrCreateSportsTournament(admin, 3L, Map.of("sportsTournamentId", 55L, "division", "INTER_SCHOOL"));
        assertThat(sportBridge.get("webPath")).isEqualTo("/sports");
        assertThat(sportBridge.get("mobilePath")).isEqualTo("/sports/tournament/55");

        when(jdbc.queryForMap(contains("FROM manacommunity.event_community WHERE id=?"), eq(77L), eq(4L)))
                .thenReturn(Map.of("id", 77L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_community_event_links"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(301L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_community_event_links WHERE id=?"), eq(301L)))
                .thenReturn(Map.of("id", 301L, "event_id", 77L, "event_category", "ANNUAL_DAY"));

        Map<String, Object> eventBridge = service.linkOrCreateCommunityEvent(admin, 3L, Map.of("eventId", 77L, "eventCategory", "ANNUAL_DAY"));
        assertThat(eventBridge.get("webPath")).isEqualTo("/events");
        assertThat(eventBridge.get("publicRegisterPath")).isEqualTo("/event-register/77");
        assertThat(eventBridge.get("mobilePath")).isEqualTo("/tabs/events");
    }

    @Test
    void onboardAcceptsUniversityAndAddMemberSupportsGranularRoles() {
        EducationAdminService service = new EducationAdminService(jdbc, communities, users, media);
        UserPrincipal principal = actor(10L, 1L);

        Community university = new Community();
        university.setId(1L);
        university.setType("UNIVERSITY");
        when(communities.findById(1L)).thenReturn(Optional.of(university));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_institutions"), eq(Long.class), any(), any(), any(), eq("UNIVERSITY"), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(150L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_institutions WHERE id=?"), eq(150L), eq(1L)))
                .thenReturn(Map.of("id", 150L, "name", "Mana Tech University", "institution_type", "UNIVERSITY"));
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(150L), eq(1L), eq(10L)))
                .thenReturn("PRINCIPAL");

        Map<String, Object> onboarded = service.onboard(principal, Map.of(
                "name", "Mana Tech University",
                "code", "MTU",
                "institutionType", "UNIVERSITY",
                "contactName", "Vice Chancellor",
                "contactEmail", "vc@mtu.edu"
        ));
        assertThat(onboarded.get("institution_type")).isEqualTo("UNIVERSITY");

        com.manacommunity.api.user.model.AppUser memberUser = new com.manacommunity.api.user.model.AppUser();
        memberUser.setId(44L);
        memberUser.setCommunity(university);
        when(users.findById(44L)).thenReturn(Optional.of(memberUser));

        for (String role : List.of("PRINCIPAL", "FINANCE_OFFICER", "TRANSPORT_MANAGER", "LIBRARIAN", "WARDEN")) {
            when(jdbc.queryForMap(contains("FROM manacommunity.education_institution_members WHERE institution_id=?"), eq(150L), eq(1L), eq(44L)))
                    .thenReturn(Map.of("user_id", 44L, "role", role, "status", "ACTIVE"));
            Map<String, Object> saved = service.addMember(principal, 150L, Map.of("userId", 44L, "role", role));
            assertThat(saved.get("role")).isEqualTo(role);
        }
    }

    @Test
    void parentDashboardUsesSecurityDefinerHelpersAndNotifyParentsPublishesAfterCommitEvent() {
        com.manacommunity.api.notification.orchestrator.UnifiedNotificationService unified =
                mock(com.manacommunity.api.notification.orchestrator.UnifiedNotificationService.class);
        EducationDashboardService svc = new EducationDashboardService(jdbc, unified);
        org.springframework.test.util.ReflectionTestUtils.setField(svc, "events", events);
        UserPrincipal apartmentParent = actor(70L, 999L);

        when(jdbc.queryForList(contains("manacommunity.education_parent_dashboard_children(?)"), eq(70L)))
                .thenReturn(List.of(Map.of("student_id", 5L, "institution_community_id", 20L)));
        when(jdbc.queryForList(contains("manacommunity.education_user_notifications(?, TRUE, 20)"), eq(70L)))
                .thenReturn(List.of(Map.of("id", 801L, "title", "Attendance update")));

        Map<String, Object> dash = svc.parentDashboard(apartmentParent);
        assertThat((List<?>) dash.get("children")).hasSize(1);
        assertThat(dash.get("unreadCount")).isEqualTo(1);

        when(jdbc.queryForList(contains("manacommunity.education_mark_notification_read(?, ?)"), eq(70L), eq(801L)))
                .thenReturn(List.of(Map.of("id", 801L, "read_at", "2026-12-02T10:00:00Z")));
        assertThat(svc.markRead(apartmentParent, 801L).get("id")).isEqualTo(801L);

        when(jdbc.queryForList(contains("SELECT DISTINCT guardian_user_id"), eq(Long.class), eq(3L), eq(20L), eq(5L)))
                .thenReturn(List.of(70L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_notifications"), eq(Long.class),
                eq(3L), eq(20L), eq(70L), eq("ATTENDANCE_ABSENT"), eq("Absent"), eq("Marked absent"), eq("ATTENDANCE"), eq(12L)))
                .thenReturn(900L);

        int count = svc.notifyParents(3L, 20L, 5L, "ATTENDANCE_ABSENT", "Absent", "Marked absent", "ATTENDANCE", 12L);
        assertThat(count).isEqualTo(1);
        verify(events).publishEvent(argThat((Object ev) ->
                ev instanceof EducationNotificationDeliveryEvent e
                        && e.notificationId().equals(900L)
                        && e.recipientUserId() == 70L));
        verifyNoInteractions(unified);
    }

    @Test
    void timetableAndCalendarDelegateToReadCacheAfterAuthAndEvictOnMutations() {
        EducationReadCache cache = mock(EducationReadCache.class);
        EducationAdminService adminService = new EducationAdminService(jdbc, communities, users, media);
        org.springframework.test.util.ReflectionTestUtils.setField(adminService, "readCache", cache);
        UserPrincipal staff = actor(12L, 4L);

        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(12L)))
                .thenReturn("PRINCIPAL");
        when(cache.loadCalendar(3L, 4L)).thenReturn(List.of(Map.of("id", 1L, "title", "Midterm")));
        assertThat(adminService.list(staff, 3L, "calendar")).hasSize(1);
        verify(cache).loadCalendar(3L, 4L);

        EducationAcademicOperationsService academicService = new EducationAcademicOperationsService(jdbc, new ObjectMapper(), media);
        org.springframework.test.util.ReflectionTestUtils.setField(academicService, "readCache", cache);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_student_guardians g"), eq(Integer.class), eq(12L), eq(4L), eq(9L)))
                .thenReturn(0);
        when(cache.loadTimetable(3L, 4L, 9L, null)).thenReturn(List.of(Map.of("id", 2L, "course_name", "Math")));
        assertThat(academicService.timetable(staff, 3L, 9L, null)).hasSize(1);
        verify(cache).loadTimetable(3L, 4L, 9L, null);

        when(jdbc.queryForMap(contains("FROM manacommunity.education_timetable_entries WHERE id=?"), eq(2L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 2L, "section_id", 9L, "academic_year_id", 1L, "course_id", 5L));
        when(jdbc.queryForMap(contains("FROM manacommunity.education_timetable_entries WHERE id=? AND community_id=?"), eq(2L), eq(4L)))
                .thenReturn(Map.of("id", 2L, "active", false));
        academicService.deactivateTimetable(staff, 3L, 2L);
        verify(cache).evictTimetables();
    }

    @Test
    void campusGranularRolesAuthorizeLibrarianWardenTransportManagerAndFinanceOfficer() {
        EducationCampusService campus = new EducationCampusService(jdbc, events);
        UserPrincipal librarian = actor(21L, 4L);
        when(jdbc.queryForObject(contains("SELECT status FROM manacommunity.education_institutions"), eq(String.class), eq(3L), eq(4L)))
                .thenReturn("VERIFIED");
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(21L)))
                .thenReturn("LIBRARIAN");
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_library_books"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(51L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_library_books"), eq(51L), eq(4L)))
                .thenReturn(Map.of("id", 51L, "title", "Clean Architecture"));
        assertThat(campus.createBook(librarian, 3L, Map.of("title", "Clean Architecture")).get("id")).isEqualTo(51L);

        // Librarian cannot create hostel rooms (WARDEN/ADMIN/OWNER/PRINCIPAL only)
        assertThatThrownBy(() -> campus.createRoom(librarian, 3L, Map.of("branchId", 1L, "building", "A", "roomNumber", "101", "capacity", 2)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void flywayMigrationsHaveUniqueVersionNumbers() throws Exception {
        Map<String, List<String>> byVersion = new HashMap<>();
        try (var stream = java.nio.file.Files.list(java.nio.file.Path.of("src/main/resources/db/migration"))) {
            stream.filter(p -> p.getFileName().toString().startsWith("V") && p.getFileName().toString().endsWith(".sql"))
                    .forEach(p -> {
                        String name = p.getFileName().toString();
                        String version = name.split("__")[0];
                        byVersion.computeIfAbsent(version, k -> new ArrayList<>()).add(name);
                    });
        }
        Map<String, List<String>> duplicates = byVersion.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        assertThat(duplicates).isEmpty();
    }

    @Test
    void bulkPromotionAndExcelImportAndPublicEnquiryConversionWork() throws Exception {
        EducationAdminService service = new EducationAdminService(jdbc, communities, users, media);
        UserPrincipal admin = actor(12L, 4L);
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(12L)))
                .thenReturn("PRINCIPAL");

        // 1. Bulk promotion
        when(jdbc.queryForMap(contains("FROM manacommunity.education_sections WHERE id=?"), eq(20L), eq(3L), eq(4L), eq(2L)))
                .thenReturn(Map.of("id", 20L, "branch_id", 1L));
        when(jdbc.queryForList(contains("FROM manacommunity.education_student_enrollments WHERE institution_id=?"), eq(3L), eq(4L), eq(1L), eq(10L)))
                .thenReturn(List.of(Map.of("id", 100L, "student_id", 7L, "branch_id", 1L)));
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM manacommunity.education_student_enrollments"), eq(Integer.class), eq(7L), eq(2L), eq(4L)))
                .thenReturn(0);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_student_enrollments"), eq(Long.class), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(200L);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_student_promotions"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(300L);

        Map<String, Object> promo = service.promoteStudents(admin, 3L, Map.of(
                "fromAcademicYearId", 1L, "fromSectionId", 10L,
                "toAcademicYearId", 2L, "toSectionId", 20L, "mode", "PROMOTE"
        ));
        assertThat(promo.get("promotedCount")).isEqualTo(1);

        // 2. Excel (.xlsx via poi-ooxml) import
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            var sheet = wb.createSheet("Students");
            var h = sheet.createRow(0);
            h.createCell(0).setCellValue("admissionNumber");
            h.createCell(1).setCellValue("givenName");
            h.createCell(2).setCellValue("familyName");
            var r = sheet.createRow(1);
            r.createCell(0).setCellValue("ADM-2026-01");
            r.createCell(1).setCellValue("Aarav");
            r.createCell(2).setCellValue("Sharma");
            wb.write(baos);
        }
        var mockFile = new org.springframework.mock.web.MockMultipartFile(
                "file", "students.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", baos.toByteArray());
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_students"), eq(Long.class),
                eq(3L), eq(4L), eq(1L), eq("ADM-2026-01"), eq("Aarav"), eq("Sharma"), any(), any(), any(), eq(12L)))
                .thenReturn(401L);
        Map<String, Object> imported = service.bulkImportStudentsFile(admin, 3L, 1L, mockFile);
        assertThat(imported.get("imported")).isEqualTo(1);

        // 3. Public admission lookup & SecurityConfig permitAll
        when(jdbc.queryForList(contains("education_public_institution_by_code(?)"), eq("MHS")))
                .thenReturn(List.of(Map.of("institution_id", 3L, "code", "MHS", "name", "Mana High School")));
        when(jdbc.queryForList(contains("education_public_institution_branches(?)"), eq("MHS")))
                .thenReturn(List.of(Map.of("branch_id", 1L, "name", "Main Campus")));
        Map<String, Object> pub = service.publicInstitutionByCode("MHS");
        assertThat(pub.get("name")).isEqualTo("Mana High School");
        assertThat((List<?>) pub.get("branches")).hasSize(1);

        String securitySource = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/java/com/manacommunity/api/config/SecurityConfig.java"));
        assertThat(securitySource).contains("/api/education/public/institutions/*").contains("/api/education/public/institutions/*/enquiries");
    }

    @Test
    void qrBusBoardingObeAttainmentInvigilatorsAndPdfsWork() {
        // 1. QR Bus Boarding + Parent Notification
        EducationCampusService campus = new EducationCampusService(jdbc, events);
        org.springframework.test.util.ReflectionTestUtils.setField(campus, "dashboard", dashboard);
        UserPrincipal staff = actor(22L, 4L);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_institutions WHERE id=? AND community_id=? AND status='VERIFIED'"), eq(Integer.class), eq(3L), eq(4L)))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE' AND role IN"), eq(Integer.class), eq(3L), eq(4L), eq(22L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_students WHERE id=?"), eq(7L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 7L));

        Map<String, Object> qr = campus.studentTransportQr(staff, 3L, 7L);
        String payload = String.valueOf(qr.get("qrPayload"));
        assertThat(payload).startsWith("MANA-BUS1:3:7:");

        when(jdbc.queryForMap(contains("FROM manacommunity.education_transport_vehicles"), eq(9L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 9L, "route_id", 2L, "registration_number", "TS09EDU1234"));
        when(jdbc.queryForObject(contains("FROM manacommunity.education_transport_boarding_logs WHERE qr_token_hash=?"), eq(Integer.class), any()))
                .thenReturn(0, 1);
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_transport_boarding_logs"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(77L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_transport_boarding_logs l"), eq(77L)))
                .thenReturn(Map.of("id", 77L, "event_type", "BOARDED", "scan_method", "QR"));

        Map<String, Object> log = campus.recordBoardingEvent(staff, 3L, 9L, Map.of("qrPayload", payload, "eventType", "BOARDED", "stopName", "Main Gate"));
        assertThat(log.get("scan_method")).isEqualTo("QR");
        verify(dashboard).notifyParents(eq(3L), eq(4L), eq(7L), eq("TRANSPORT_BOARDED"), anyString(), anyString(), eq("TRANSPORT_BOARDING"), eq(77L));

        assertThatThrownBy(() -> campus.recordBoardingEvent(staff, 3L, 9L, Map.of("qrPayload", payload, "eventType", "BOARDED")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("already used");
        assertThatThrownBy(() -> campus.recordBoardingEvent(staff, 3L, 9L, Map.of("qrPayload", "MANA-BUS:3:7:deadbeef", "eventType", "BOARDED")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Legacy static bus QR is disabled");

        // 2. OBE CO-PO Attainment & Question Paper / Consolidated Marks PDFs
        EducationAcademicOperationsService ops = new EducationAcademicOperationsService(jdbc, new ObjectMapper(), media);
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(22L)))
                .thenReturn("PRINCIPAL");
        when(jdbc.queryForMap(contains("FROM manacommunity.education_courses WHERE id=?"), eq(8L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 8L, "code", "CS101", "name", "Data Structures"));
        when(jdbc.queryForList(contains("FROM manacommunity.education_exam_marks m"), eq(3L), eq(4L), eq(8L)))
                .thenReturn(List.of(
                        Map.of("student_id", 1L, "score", 85.0, "maximum_score", 100.0),
                        Map.of("student_id", 2L, "score", 72.0, "maximum_score", 100.0),
                        Map.of("student_id", 3L, "score", 90.0, "maximum_score", 100.0),
                        Map.of("student_id", 4L, "score", 65.0, "maximum_score", 100.0)
                ));
        when(jdbc.queryForList(contains("FROM manacommunity.education_course_outcomes"), eq(3L), eq(4L), eq(8L)))
                .thenReturn(List.of(Map.of("id", 1L, "co_code", "CO1", "description", "Trees & Graphs", "bloom_level", "APPLY")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_co_po_mappings m"), eq(3L), eq(4L), eq(8L)))
                .thenReturn(List.of(Map.of("course_outcome_id", 1L, "program_outcome_id", 1L, "correlation_level", 3, "co_code", "CO1", "po_code", "PO1", "po_description", "Engineering Knowledge")));

        Map<String, Object> obe = ops.courseObeAttainment(staff, 3L, 8L, null, 60.0);
        assertThat(obe.get("directAttainmentPercent")).isEqualTo(100.0);
        assertThat(obe.get("directAttainmentLevel")).isEqualTo(3);
        assertThat((List<?>) obe.get("poAttainments")).hasSize(1);

        // Question paper PDF (must start with %PDF-1.4 and exclude answer key)
        when(jdbc.queryForMap(contains("FROM manacommunity.education_examinations e"), eq(50L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 50L, "course_id", 8L, "title", "Midterm", "course_code", "CS101", "course_name", "Data Structures", "section_name", "A", "institution_name", "Mana Tech", "exam_date", "2026-12-10", "maximum_score", 100));
        when(jdbc.queryForList(contains("FROM manacommunity.education_question_bank"), eq(3L), eq(4L), eq(8L), eq(20)))
                .thenReturn(List.of(Map.of("id", 1L, "question_type", "MULTIPLE_CHOICE", "prompt", "Time complexity of binary search?", "choices", "[\"O(log n)\",\"O(n)\"]", "marks", 2)));
        byte[] qpPdf = ops.questionPaperPdf(staff, 3L, 50L, null, null);
        assertThat(new String(qpPdf, StandardCharsets.US_ASCII)).startsWith("%PDF-1.4").contains("EXAMINATION QUESTION PAPER");
    }

    @Test
    void paymentAdapterDefaultsToCashfreeAndBillingSchedulerSetsTenantContext() {
        EducationPaymentGatewayAdapter adapter = new EducationPaymentGatewayAdapter(walletService, razorpayProperties);
        Map<String, Object> opts = adapter.resolveCheckoutOptions(4L);
        assertThat(opts.get("primaryGateway")).isEqualTo("CASHFREE");
        assertThat(opts.get("gatewayOptions").toString()).contains("CASHFREE");

        EducationFinanceService finSvc = mock(EducationFinanceService.class);
        org.springframework.transaction.support.TransactionTemplate tx = new org.springframework.transaction.support.TransactionTemplate(
                mock(org.springframework.transaction.PlatformTransactionManager.class));
        EducationBillingScheduler scheduler = new EducationBillingScheduler(jdbc, finSvc, tx);
        when(jdbc.queryForList(contains("education_verified_institution_tenants()")))
                .thenReturn(List.of(Map.of("institution_id", 3L, "community_id", 4L, "created_by", 12L)));
        when(jdbc.queryForObject(contains("set_config('app.current_community_id'"), eq(String.class), eq("4"))).thenReturn("4");
        when(finSvc.generateRecurringBillingSystem(eq(3L), eq(4L), eq(12L), anyString(), any(), isNull()))
                .thenReturn(Map.of("generatedInvoices", 5));
        when(finSvc.runDunningSystem(3L, 4L)).thenReturn(Map.of("remindersQueued", 2));

        scheduler.runMonthlyRecurringBilling();
        scheduler.runDailyOverdueDunning();
        verify(finSvc).generateRecurringBillingSystem(eq(3L), eq(4L), eq(12L), anyString(), any(), isNull());
        verify(finSvc).runDunningSystem(3L, 4L);
    }

    @Test
    void p2DigitalDiaryEventTicketingGalleryPublicMicrositeAndSaasModuleGatingWork() throws Exception {
        // 1. Digital Diary create + parent notification + guardian acknowledge
        EducationStudentService stuSvc = new EducationStudentService(jdbc, users, media, dashboard);
        UserPrincipal staff = actor(20L, 4L);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_institution_members"), eq(Integer.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_students WHERE id=?"), eq(7L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 7L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_digital_diary_entries"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(88L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_digital_diary_entries WHERE id=?"), eq(88L), eq(4L)))
                .thenReturn(Map.of("id", 88L, "title", "Science Lab Notes", "entry_type", "CLASSWORK"));
        Map<String, Object> diary = stuSvc.createDiaryEntry(staff, 3L, Map.of("branchId", 1L, "sectionId", 2L, "studentId", 7L, "title", "Science Lab Notes", "notes", "Bring lab coat"));
        assertThat(diary.get("id")).isEqualTo(88L);
        verify(dashboard).notifyParents(eq(3L), eq(4L), eq(7L), eq("DIGITAL_DIARY"), anyString(), anyString(), eq("DIARY_ENTRY"), eq(88L));

        // 2. Horizontal Mana Ticketing & Event Gallery Bridge (reusing event_ticket_categories & event_gallery_item)
        EducationEcosystemService ecoSvc = new EducationEcosystemService(jdbc);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_institution_members m JOIN manacommunity.education_institutions"), eq(Integer.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("SELECT role FROM manacommunity.education_institution_members"), eq(3L), eq(4L), eq(20L)))
                .thenReturn(Map.of("role", "PRINCIPAL"));
        when(jdbc.queryForMap(contains("FROM manacommunity.education_community_event_links"), eq(3L), eq(4L), eq(77L)))
                .thenReturn(Map.of("id", 5L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.event_ticket_categories"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(501L);
        when(jdbc.queryForMap(contains("FROM manacommunity.event_ticket_categories WHERE id=?"), eq(501L)))
                .thenReturn(Map.of("id", 501L, "name", "Parent VIP Pass", "price", 250.0));
        Map<String, Object> ticket = ecoSvc.addEventTicketCategory(staff, 3L, 77L, Map.of("name", "Parent VIP Pass", "price", 250));
        assertThat(ticket.get("publicRegisterPath")).isEqualTo("/event-register/77");

        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.event_gallery_item"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(601L);
        when(jdbc.queryForMap(contains("FROM manacommunity.event_gallery_item WHERE id=?"), eq(601L)))
                .thenReturn(Map.of("id", 601L, "album_name", "Annual Day 2026"));
        Map<String, Object> gallery = ecoSvc.addEventGalleryItem(staff, 3L, 77L, Map.of("url", "https://cdn.mana.app/photo1.jpg", "albumName", "Annual Day 2026", "caption", "Stage dance"));
        assertThat(gallery.get("id")).isEqualTo(601L);

        // 3. Public Institution Microsite + SecurityConfig permitAll
        EducationAdminService adminSvc = new EducationAdminService(jdbc, communities, users, media);
        when(jdbc.queryForList(contains("education_public_institution_by_code(?)"), eq("MHS")))
                .thenReturn(List.of(Map.of("institution_id", 3L, "code", "MHS", "name", "Mana High School")));
        when(jdbc.queryForList(contains("education_public_institution_branches(?)"), eq("MHS"))).thenReturn(List.of());
        when(jdbc.queryForList(contains("education_public_microsite_courses(?)"), eq("MHS"))).thenReturn(List.of(Map.of("code", "MATH10", "name", "Mathematics")));
        when(jdbc.queryForList(contains("education_public_microsite_events(?)"), eq("MHS"))).thenReturn(List.of(Map.of("event_id", 77L, "title", "Annual Day")));
        when(jdbc.queryForList(contains("education_public_microsite_gallery(?)"), eq("MHS"))).thenReturn(List.of(Map.of("gallery_id", 601L)));
        when(jdbc.queryForList(contains("education_public_microsite_sports(?)"), eq("MHS"))).thenReturn(List.of());
        when(jdbc.queryForList(contains("education_public_microsite_stats(?)"), eq("MHS"))).thenReturn(List.of(Map.of("courses_count", 1L)));
        Map<String, Object> microsite = adminSvc.publicInstitutionMicrosite("MHS");
        assertThat(microsite.get("applyPath")).isEqualTo("/education/apply/MHS");
        assertThat((List<?>) microsite.get("events")).hasSize(1);
        assertThat((List<?>) microsite.get("gallery")).hasSize(1);

        String securitySource = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/java/com/manacommunity/api/config/SecurityConfig.java"));
        assertThat(securitySource).contains("/api/education/public/institutions/*/microsite");

        // 4. Module-Level SaaS Feature Gating (enforces disabled override & strict gating -> 402 PAYMENT_REQUIRED)
        EducationModuleGateService gate = new EducationModuleGateService(jdbc, new ObjectMapper());
        when(jdbc.queryForList(contains("FROM manacommunity.education_institution_subscriptions s"), eq(3L), eq(4L)))
                .thenReturn(List.of(Map.of(
                        "plan_code", "FREE_PILOT",
                        "plan_name", "Pilot Starter",
                        "status", "ACTIVE",
                        "modules_json", "[\"ADMIN\",\"STUDENTS\",\"DIARY\"]",
                        "overrides_json", "{\"HOSTEL\":true,\"DIARY\":false}"
                )));
        Map<String, Object> resolved = gate.resolvedModules(3L, 4L);
        assertThat(resolved.get("enabledModules").toString()).contains("HOSTEL").doesNotContain("DIARY");
        assertThatThrownBy(() -> gate.requireModule(3L, 4L, "DIARY"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.PAYMENT_REQUIRED));
    }

    @Test
    void v632SeatingOmrExplainerCanteenTrendsModerationAndBridgesWork() {
        UserPrincipal principal = actor(20L, 4L);
        org.mockito.Mockito.lenient().when(jdbc.queryForObject(contains("FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn("PRINCIPAL");
        org.mockito.Mockito.lenient().when(jdbc.queryForObject(contains("FROM manacommunity.education_institution_members m JOIN manacommunity.education_institutions"), eq(Integer.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn(1);
        org.mockito.Mockito.lenient().when(jdbc.queryForMap(contains("SELECT role FROM manacommunity.education_institution_members"), eq(3L), eq(4L), eq(20L)))
                .thenReturn(Map.of("role", "PRINCIPAL"));
        org.mockito.Mockito.lenient().when(jdbc.queryForObject(contains("FROM manacommunity.education_student_guardians"), eq(Integer.class), eq(20L), eq(4L), eq(2L), eq(1L)))
                .thenReturn(0);

        // 1. Exam Seating Auto-Assign + PDF & OMR Batch Evaluation + Report Card Explainer
        EducationAcademicOperationsService ops = new EducationAcademicOperationsService(jdbc, new ObjectMapper(), media);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_examinations WHERE id=? AND institution_id=?"), eq(50L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 50L, "title", "Midterm", "section_id", 2L, "academic_year_id", 1L, "course_id", 8L, "maximum_score", 100.0, "status", "COMPLETED", "exam_date", "2026-10-01"));
        when(jdbc.queryForMap(contains("SELECT id,section_id,academic_year_id FROM manacommunity.education_examinations"), eq(50L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 50L, "section_id", 2L, "academic_year_id", 1L));
        when(jdbc.queryForList(contains("FROM manacommunity.education_student_enrollments enr"), eq(3L), eq(4L), any(), any()))
                .thenReturn(List.of(Map.of("student_id", 7L, "admission_number", "ADM07", "given_name", "Aarav", "family_name", "Rao")));
        when(jdbc.queryForList(contains("FROM manacommunity.education_exam_seating_allocations"), eq(50L), eq(3L), eq(4L)))
                .thenReturn(List.of(Map.of("id", 1L, "student_id", 7L, "room_number", "Hall-A", "seat_number", "S01", "roll_label", "ADM07", "given_name", "Aarav", "family_name", "Rao")));

        Map<String, Object> seated = ops.autoAssignSeating(principal, 3L, 50L, Map.of("roomsCsv", "Hall-A,Hall-B", "seatsPerRoom", 20));
        assertThat(seated.get("assignedCount")).isEqualTo(1);

        when(jdbc.queryForMap(contains("JOIN manacommunity.education_institutions i ON i.id=e.institution_id"), eq(50L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 50L, "title", "Midterm", "course_name", "Math", "section_name", "Sec A", "institution_name", "Mana High", "exam_date", "2026-10-01"));
        byte[] seatingPdf = ops.seatingChartPdf(principal, 3L, 50L);
        assertThat(new String(seatingPdf)).startsWith("%PDF-1.4");

        when(jdbc.queryForMap(contains("FROM manacommunity.education_student_enrollments WHERE student_id=?"), eq(7L), eq(3L), eq(4L), eq(2L), eq(1L)))
                .thenReturn(Map.of("id", 99L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_exam_marks"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(301L);
        Map<String, Object> omr = ops.evaluateOmrBatch(principal, 3L, 50L, Map.of(
                "answerKey", Map.of("1", "A", "2", "C"),
                "marksPerCorrect", 5,
                "negativeMarks", 1,
                "sheets", List.of(Map.of("studentId", 7L, "responses", Map.of("1", "A", "2", "B")))
        ));
        assertThat(omr.get("evaluatedCount")).isEqualTo(1);

        when(jdbc.queryForMap(contains("FROM manacommunity.education_report_cards rc"), eq(11L), eq(7L), eq(3L), eq(4L)))
                .thenReturn(Map.of(
                        "id", 11L, "student_id", 7L, "term", "TERM_1", "status", "PUBLISHED",
                        "given_name", "Aarav", "family_name", "Rao",
                        "snapshot_json", "{\"attendance\":{\"total\":20,\"present\":19},\"examinations\":[{\"course\":\"Math\",\"score\":92,\"maximum_score\":100}]}"
                ));
        Map<String, Object> explained = ops.explainReportCard(principal, 3L, 7L, 11L, Map.of());
        assertThat(explained.get("generationMode")).isEqualTo("TEMPLATE_SUMMARY");
        assertThat(explained.get("narrative").toString()).contains("Aarav Rao").contains("95.0%");

        // 2. CANTEEN recurring plan & Trends analytics
        EducationFinanceService fin = new EducationFinanceService(jdbc, events, new ObjectMapper(), dashboard, walletService, razorpayProperties);
        when(jdbc.queryForObject(contains("FROM manacommunity.education_institutions WHERE id=? AND community_id=?"), eq(String.class), eq(3L), eq(4L)))
                .thenReturn("VERIFIED");
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_recurring_billing_plans"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(401L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_recurring_billing_plans WHERE id=?"), eq(401L), eq(4L)))
                .thenReturn(Map.of("id", 401L, "charge_type", "CANTEEN", "name", "Monthly Tiffin"));
        Map<String, Object> canteenPlan = fin.createRecurringPlan(principal, 3L, Map.of("chargeType", "CANTEEN", "name", "Monthly Tiffin", "amount", 1200));
        assertThat(canteenPlan.get("charge_type")).isEqualTo("CANTEEN");

        EducationCareerService career = new EducationCareerService(jdbc, media);
        lenient().when(jdbc.queryForList(contains("GROUP BY attendance_date"), eq(3L), eq(4L), eq(30)))
                .thenReturn(List.of(Map.of("day", "2026-12-01", "total", 30, "present", 28, "absent", 2)));
        lenient().when(jdbc.queryForList(contains("DATE_TRUNC('month',created_at)"), eq(3L), eq(4L)))
                .thenReturn(List.of(Map.of("month", "2026-12", "invoiced", 50000, "collected", 42000)));
        lenient().when(jdbc.queryForList(contains("WHEN CURRENT_DATE - i.due_date"), eq(3L), eq(4L)))
                .thenReturn(List.of(Map.of("bucket", "0_30_DAYS", "invoice_count", 2, "overdue_amount", 8000)));
        lenient().when(jdbc.queryForList(contains("FROM manacommunity.education_sections sec"), eq(3L), eq(4L)))
                .thenReturn(List.of(Map.of("section_id", 2L, "section_name", "Sec A", "avg_percent", 84.5)));
        lenient().when(jdbc.queryForList(contains("DATE_TRUNC('month',e.exam_date)"), eq(3L), eq(4L)))
                .thenReturn(List.of(Map.of("month", "2026-12", "graded_count", 15, "avg_percent", 82.0)));
        lenient().when(jdbc.queryForList(contains("FROM manacommunity.education_teacher_allocations ta"), eq(3L), eq(4L)))
                .thenReturn(List.of(Map.of("teacher_user_id", 20L, "teacher_name", "Teacher #20", "weekly_periods", 12)));
        lenient().when(jdbc.queryForMap(contains("COUNT(*) AS total_students"), eq(3L), eq(4L), eq(3L), eq(4L)))
                .thenReturn(Map.of("total_students", 20, "admitted_students", 18, "graduated_students", 1, "withdrawn_or_rejected", 1, "internal_transfers", 2));
        lenient().when(jdbc.queryForList(contains("FROM manacommunity.education_branches b"), eq(3L), eq(4L)))
                .thenReturn(List.of(Map.of("branch_id", 1L, "branch_name", "Main", "active_students", 18, "fee_collected", 42000)));
        lenient().when(jdbc.queryForList(contains("FROM manacommunity.education_courses c"), eq(3L), eq(4L)))
                .thenReturn(List.of(Map.of("course_id", 5L, "course_name", "Math", "completed_lesson_plans", 4, "total_lesson_plans", 6)));
        Map<String, Object> trends = career.analyticsTrends(principal, 3L, 30);
        assertThat((List<?>) trends.get("attendanceDaily")).hasSize(1);
        assertThat((List<?>) trends.get("overdueAging")).hasSize(1);
        assertThat((List<?>) trends.get("teacherWorkload")).hasSize(1);
        assertThat((List<?>) trends.get("branchComparison")).hasSize(1);
        assertThat((List<?>) trends.get("courseCompletion")).hasSize(1);

        // 3. Cross-community moderation & Commerce/SchoolBus horizontal bridge links
        EducationEcosystemService eco = new EducationEcosystemService(jdbc);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_network_posts WHERE id=?"), eq(19L)))
                .thenReturn(Map.of("institution_id", 3L, "community_id", 4L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_moderation_reports"), eq(Long.class), eq(3L), eq(4L), eq(20L), eq(4L), eq("NETWORK_POST"), eq(19L), eq("Spam post")))
                .thenReturn(901L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_moderation_reports WHERE id=?"), eq(901L)))
                .thenReturn(Map.of("id", 901L, "status", "OPEN", "target_type", "NETWORK_POST", "target_id", 19L));
        Map<String, Object> modReport = eco.createModerationReport(principal, Map.of("targetType", "NETWORK_POST", "targetId", 19L, "reason", "Spam post"));
        assertThat(modReport.get("status")).isEqualTo("OPEN");

        when(jdbc.queryForMap(contains("FROM manacommunity.education_moderation_reports WHERE id=? AND institution_id=?"), eq(901L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 901L, "target_type", "NETWORK_POST", "target_id", 19L));
        eco.reviewModerationReport(principal, 3L, 901L, Map.of("status", "RESOLVED", "hideTarget", true, "resolutionNote", "Removed from feed"));
        verify(jdbc).update(contains("UPDATE manacommunity.education_network_posts SET visibility='INSTITUTION'"), eq(19L), eq(3L), eq(4L));

        when(jdbc.queryForMap(contains("FROM manacommunity.education_marketplace_listings WHERE id=? AND institution_id=?"), eq(15L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 15L));
        when(jdbc.queryForMap(contains("FROM manacommunity.education_marketplace_listings WHERE id=?"), eq(15L)))
                .thenReturn(Map.of("id", 15L, "commerce_product_id", 888L));
        Map<String, Object> linkedCommerce = eco.linkListingToCommerce(principal, 3L, 15L, Map.of("commerceProductId", 888L));
        assertThat(linkedCommerce.get("commerce_product_id")).isEqualTo(888L);

        EducationCampusService campus = new EducationCampusService(jdbc, events);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_transport_routes WHERE id=? AND institution_id=?"), eq(12L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 12L));
        when(jdbc.queryForMap(contains("FROM manacommunity.education_transport_routes WHERE id=?"), eq(12L)))
                .thenReturn(Map.of("id", 12L, "schoolbus_route_id", 444L));
        Map<String, Object> linkedBus = campus.linkTransportToSchoolBus(principal, 3L, 12L, Map.of("schoolbusRouteId", 444L));
        assertThat(linkedBus.get("schoolbus_route_id")).isEqualTo(444L);
    }

    @Test
    void v634TeacherTimetableHostelLeaveAndIdCardPayslipPdfsWorkCleanly() {
        UserPrincipal principal = actor(20L, 4L);

        // 1. Teacher timetable & weekly workload hours
        EducationAcademicOperationsService ops = new EducationAcademicOperationsService(jdbc, new ObjectMapper(), media);
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn("TEACHER");
        when(jdbc.queryForList(contains("WHERE t.institution_id=? AND t.community_id=? AND t.teacher_user_id=?"), eq(3L), eq(4L), eq(20L)))
                .thenReturn(List.of(
                        Map.of("id", 1L, "day_of_week", 1, "starts_at", java.sql.Time.valueOf("09:00:00"), "ends_at", java.sql.Time.valueOf("10:00:00"), "course_name", "Physics"),
                        Map.of("id", 2L, "day_of_week", 2, "starts_at", java.sql.Time.valueOf("11:00:00"), "ends_at", java.sql.Time.valueOf("11:45:00"), "course_name", "Physics")
                ));
        Map<String, Object> tt = ops.teacherTimetable(principal, 3L, 20L, null);
        assertThat(tt.get("totalPeriods")).isEqualTo(2);
        assertThat(tt.get("weeklyMinutes")).isEqualTo(105L);
        assertThat(tt.get("weeklyHours")).isEqualTo(1.8);

        // 2. Hostel leave request + warden approval
        EducationCampusService campus = new EducationCampusService(jdbc, events);
        when(jdbc.queryForObject(contains("role IN ('OWNER','ADMIN','PRINCIPAL','TRANSPORT_MANAGER','LIBRARIAN','WARDEN','STAFF')"), eq(Integer.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=? AND status='ADMITTED'"), eq(7L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 7L));
        when(jdbc.queryForMap(contains("FROM manacommunity.education_hostel_allocations WHERE institution_id=?"), eq(3L), eq(4L), eq(7L)))
                .thenReturn(Map.of("id", 55L, "room_id", 9L));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_hostel_leaves"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(301L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_hostel_leaves l JOIN"), eq(301L)))
                .thenReturn(Map.of("id", 301L, "status", "PENDING", "leave_type", "HOME_VISIT", "building", "Block A", "room_number", "101"));
        Map<String, Object> createdLeave = campus.createHostelLeave(principal, 3L, Map.of(
                "studentId", 7L,
                "leaveType", "HOME_VISIT",
                "reason", "Family function",
                "startsAt", "2026-12-10T09:00:00+05:30",
                "expectedReturnAt", "2026-12-12T18:00:00+05:30"
        ));
        assertThat(createdLeave.get("leave_type")).isEqualTo("HOME_VISIT");

        when(jdbc.queryForObject(contains("FROM manacommunity.education_institutions WHERE id=? AND community_id=?"), eq(String.class), eq(3L), eq(4L)))
                .thenReturn("VERIFIED");
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=?"), eq(String.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn("WARDEN");
        when(jdbc.queryForMap(contains("FROM manacommunity.education_hostel_leaves WHERE id=? AND institution_id=?"), eq(301L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 301L, "status", "PENDING", "student_id", 7L));
        campus.hostelLeaveAction(principal, 3L, 301L, "review", Map.of("decision", "APPROVED", "note", "Parent confirmed"));
        verify(jdbc).update(contains("UPDATE manacommunity.education_hostel_leaves SET status=?"), eq("APPROVED"), eq(20L), eq("Parent confirmed"), eq(301L));

        // 3. Staff Payslip PDF & Student ID Card PDF
        when(jdbc.queryForMap(contains("FROM manacommunity.education_payroll_lines l"), eq(81L), eq(12L), eq(3L), eq(4L)))
                .thenReturn(Map.ofEntries(
                        Map.entry("id", 81L),
                        Map.entry("user_id", 20L),
                        Map.entry("period_month", "2026-12-01"),
                        Map.entry("status", "PAID"),
                        Map.entry("gross_amount", "55000.00"),
                        Map.entry("deduction_amount", "5000.00"),
                        Map.entry("net_amount", "50000.00"),
                        Map.entry("institution_name", "Mana High"),
                        Map.entry("institution_code", "MHS"),
                        Map.entry("full_name", "Anita Sharma"),
                        Map.entry("email", "anita@mana.local")
                ));
        byte[] payslip = campus.payslipPdf(principal, 3L, 12L, 81L);
        assertThat(new String(payslip, 0, 8, StandardCharsets.US_ASCII)).startsWith("%PDF-1.4");

        EducationStudentService studentService = new EducationStudentService(jdbc, users, media, dashboard);
        when(jdbc.queryForMap(contains("SELECT * FROM manacommunity.education_students WHERE id=?"), eq(7L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 7L, "admission_number", "ADM-7", "given_name", "Aarav", "family_name", "Rao", "blood_group", "O+"));
        when(jdbc.queryForObject(contains("role IN ('OWNER','ADMIN','PRINCIPAL','TEACHER','FINANCE_OFFICER','TRANSPORT_MANAGER','LIBRARIAN','WARDEN','STAFF')"), eq(Integer.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_student_id_cards"), eq(7L), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 1L, "card_number", "ADM-7", "status", "ACTIVE", "issued_at", "2026-12-01"));
        when(jdbc.queryForMap(contains("SELECT name,code FROM manacommunity.education_institutions"), eq(3L), eq(4L)))
                .thenReturn(Map.of("name", "Mana High", "code", "MHS"));
        byte[] idPdf = studentService.idCardPdf(principal, 3L, 7L);
        assertThat(new String(idPdf, 0, 8, StandardCharsets.US_ASCII)).startsWith("%PDF-1.4");
    }

    @Test
    void v635AttendanceCorrectionRequiresReasonAdminForPastDateAndRecordsAudit() {
        EducationStudentService studentService = new EducationStudentService(jdbc, users, media, dashboard);
        UserPrincipal teacher = actor(21L, 2L);
        UserPrincipal adminPrincipal = actor(22L, 2L);

        when(jdbc.queryForList(contains("FROM manacommunity.education_student_enrollments"), eq(5L), eq(2L), eq(7L)))
                .thenReturn(List.of(Map.of("id", 33L, "section_id", 11L, "academic_year_id", 4L, "enrolled_on", Date.valueOf(LocalDate.now().minusDays(30)))));
        when(jdbc.queryForList(contains("SELECT id,status FROM manacommunity.education_attendance_records"), eq(7L), eq(5L), eq(2L), any()))
                .thenReturn(List.of(Map.of("id", 501L, "status", "ABSENT")));

        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(5L), eq(2L), eq(21L)))
                .thenReturn("TEACHER");
        when(jdbc.queryForObject(contains("FROM manacommunity.education_teacher_allocations"), eq(Integer.class), eq(7L), eq(2L), eq(21L)))
                .thenReturn(1);

        // Same-day correction without reason fails
        assertThatThrownBy(() -> studentService.recordAttendance(teacher, 5L, 7L, Map.of("status", "PRESENT")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("correctionReason");

        // Past-date correction by teacher (not ADMIN/PRINCIPAL) fails
        String yesterday = LocalDate.now().minusDays(1).toString();
        assertThatThrownBy(() -> studentService.recordAttendance(teacher, 5L, 7L, Map.of("attendanceDate", yesterday, "status", "PRESENT", "correctionReason", "Late slip")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Past-date attendance corrections");

        // Past-date correction by PRINCIPAL with reason succeeds and inserts audit row
        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(5L), eq(2L), eq(22L)))
                .thenReturn("PRINCIPAL");
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_attendance_records"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(501L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_attendance_records WHERE id=?"), eq(501L), eq(2L)))
                .thenReturn(Map.of("id", 501L, "status", "PRESENT"));

        Map<String, Object> updated = studentService.recordAttendance(adminPrincipal, 5L, 7L, Map.of(
                "attendanceDate", yesterday,
                "status", "PRESENT",
                "correctionReason", "Medical excuse verified"
        ));
        assertThat(updated.get("status")).isEqualTo("PRESENT");
        verify(jdbc).update(contains("INSERT INTO manacommunity.education_attendance_audit"), eq(5L), eq(2L), eq(501L), eq(7L), any(), eq("ABSENT"), eq("PRESENT"), eq("Medical excuse verified"), eq(22L));
    }

    @Test
    void v638ParentIdentityVaultVersioningDownloadAuditAndLifecycleWorkCleanly() {
        EducationStudentService svc = new EducationStudentService(jdbc, users, media, dashboard);
        UserPrincipal parent = actor(55L, 9L);

        when(jdbc.queryForList(contains("FROM manacommunity.education_parent_children_directory"), eq(55L)))
                .thenReturn(List.of(
                        Map.of("id", 1L, "institution_name", "School A", "institution_community_id", 2L),
                        Map.of("id", 2L, "institution_name", "School B", "institution_community_id", 3L)
                ));
        List<Map<String, Object>> children = svc.children(parent);
        assertThat(children).hasSize(2);

        UserPrincipal staff = actor(20L, 2L);
        UUID mediaUuid = UUID.randomUUID();
        var file = new com.manacommunity.api.media.entity.MediaObject();
        file.setExternalId(mediaUuid);
        file.setCommunityId(2L);
        file.setModule(com.manacommunity.api.media.entity.MediaModule.EDUCATION);
        file.setModuleId("student-7");
        file.setUploadedBy(20L);
        when(media.findByExternalIdAndCommunityIdAndDeletedFalse(mediaUuid, 2L)).thenReturn(Optional.of(file));
        when(jdbc.queryForMap(contains("FROM manacommunity.education_students WHERE id=?"), eq(7L), eq(5L), eq(2L)))
                .thenReturn(Map.of("id", 7L, "student_code", "STU-7", "status", "GRADUATED", "admission_date", Date.valueOf(LocalDate.of(2024, 6, 1))));
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM manacommunity.education_institution_members"), eq(Integer.class), eq(5L), eq(2L), eq(20L)))
                .thenReturn(1);
        when(jdbc.queryForList(contains("WHERE institution_id=? AND community_id=? AND student_id=? AND document_type=? AND is_latest=TRUE"), eq(5L), eq(2L), eq(7L), eq("BIRTH_CERTIFICATE")))
                .thenReturn(List.of(Map.of("id", 10L, "version_number", 1)));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_student_documents"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), eq(2), eq(10L), any(), any(), any()))
                .thenReturn(11L);
        when(jdbc.queryForMap(contains("FROM manacommunity.education_student_documents WHERE id=?"), eq(11L), eq(2L)))
                .thenReturn(Map.of("id", 11L, "version_number", 2, "is_latest", true));

        Map<String, Object> versioned = svc.attachDocument(staff, 5L, 7L, Map.of(
                "mediaId", mediaUuid.toString(),
                "documentType", "BIRTH_CERTIFICATE",
                "displayName", "Birth Cert v2",
                "issuer", "Municipal Corp",
                "guardianVisible", true
        ));
        assertThat(versioned.get("version_number")).isEqualTo(2);
        verify(jdbc).update(contains("SET is_latest=FALSE"), eq(5L), eq(2L), eq(7L), eq("BIRTH_CERTIFICATE"));
        verify(jdbc).update(contains("INSERT INTO manacommunity.education_student_document_audit"), eq(5L), eq(2L), eq(11L), eq(7L), eq(20L), eq("VERSION"), any());

        when(jdbc.queryForMap(contains("FROM manacommunity.education_student_documents WHERE id=? AND institution_id=?"), eq(11L), eq(5L), eq(2L)))
                .thenReturn(Map.of("id", 11L, "student_id", 7L, "visibility", "GUARDIAN", "status", "APPROVED"));
        Map<String, Object> dl = svc.recordDocumentDownload(staff, 5L, 11L);
        assertThat(dl.get("downloadAudited")).isEqualTo(true);
        verify(jdbc).update(contains("INSERT INTO manacommunity.education_student_document_audit"), eq(5L), eq(2L), eq(11L), eq(7L), eq(20L), eq("DOWNLOAD"), any());

        Map<String, Object> lifecycle = svc.studentLifecycle(staff, 5L, 7L);
        assertThat(lifecycle).containsKeys("student", "enrollments", "promotions", "transfers", "reportCards", "certificates", "stages");
        assertThat((List<?>) lifecycle.get("stages")).isNotEmpty();
    }

    @Test
    void v638GraduationAutoAlumniExpandedAnalyticsAndPortabilityExportWork() {
        EducationAdminService adminSvc = new EducationAdminService(jdbc, communities, users, media);
        UserPrincipal admin = actor(20L, 4L);

        when(jdbc.queryForObject(contains("SELECT role FROM manacommunity.education_institution_members"), eq(String.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn("ADMIN");
        when(jdbc.queryForList(contains("FROM manacommunity.education_student_enrollments WHERE institution_id=?"), eq(3L), eq(4L), eq(10L), eq(100L)))
                .thenReturn(List.of(Map.of("id", 50L, "student_id", 7L, "branch_id", 2L)));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_student_promotions"), eq(Long.class), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(701L);
        when(jdbc.queryForList(contains("FROM manacommunity.education_alumni_profiles WHERE institution_id=?"), eq(Long.class), eq(3L), eq(4L), eq(7L)))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("FROM manacommunity.education_student_accounts WHERE institution_id=?"), eq(Long.class), eq(3L), eq(4L), eq(7L)))
                .thenReturn(List.of(99L));
        when(jdbc.queryForObject(contains("FROM manacommunity.education_academic_years WHERE id=?"), eq(Integer.class), eq(10L), eq(3L), eq(4L)))
                .thenReturn(2026);
        when(jdbc.queryForList(contains("FROM manacommunity.education_sections sec JOIN manacommunity.education_classes c"), eq(String.class), eq(100L), eq(4L)))
                .thenReturn(List.of("Grade 12"));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_alumni_profiles"), eq(Long.class), eq(3L), eq(4L), eq(7L), eq(99L), eq(2026), any(), eq("Grade 12"), eq(20L)))
                .thenReturn(801L);

        Map<String, Object> gradOut = adminSvc.promoteStudents(admin, 3L, Map.of(
                "mode", "GRADUATE",
                "fromAcademicYearId", 10L,
                "fromSectionId", 100L
        ));
        assertThat(gradOut.get("graduatedCount")).isEqualTo(1);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> gradRecs = (List<Map<String, Object>>) gradOut.get("records");
        assertThat(gradRecs.get(0).get("alumniProfileId")).isEqualTo(801L);

        EducationCareerService career = new EducationCareerService(jdbc, media);
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM manacommunity.education_institution_members"), eq(Integer.class), eq(3L), eq(4L), eq(20L)))
                .thenReturn(1);
        when(jdbc.queryForMap(contains("SELECT role FROM manacommunity.education_institution_members"), eq(3L), eq(4L), eq(20L)))
                .thenReturn(Map.of("role", "ADMIN"));
        when(jdbc.queryForMap(contains("FROM manacommunity.education_institutions WHERE id=? AND community_id=?"), eq(3L), eq(4L)))
                .thenReturn(Map.of("id", 3L, "name", "Mana High"));
        when(jdbc.queryForObject(contains("INSERT INTO manacommunity.education_data_export_logs"), eq(Long.class), eq(3L), eq(4L), anyString(), anyInt(), eq(20L)))
                .thenReturn(902L);

        Map<String, Object> bundle = career.exportInstitutionBundle(admin, 3L);
        assertThat(bundle.get("exportId")).isEqualTo(902L);
        assertThat(bundle.get("schemaVersion")).isEqualTo("mana.education.portability.v1");
        assertThat((Integer) bundle.get("recordCount")).isGreaterThanOrEqualTo(1);
    }
}
