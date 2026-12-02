package com.manacommunity.api.academy;

import com.manacommunity.api.academy.entity.*;
import com.manacommunity.api.academy.repository.*;
import com.manacommunity.api.academy.service.AcademyService;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AcademyHardeningTest {

    @Mock private AcademyProgramRepository programRepo;
    @Mock private AcademyEnrollmentRepository enrollmentRepo;
    @Mock private AcademyProgramSessionRepository sessionRepo;
    @Mock private AcademyInstructorRepository instructorRepo;
    @Mock private AcademyAttendanceRepository attendanceRepo;
    @Mock private AcademyReviewRepository reviewRepo;
    @Mock private AcademyCertificateRepository certificateRepo;
    @Mock private JdbcTemplate jdbc;
    @Mock private UnifiedNotificationService notifications;

    private AcademyService service;

    @BeforeEach
    void setUp() {
        service = new AcademyService(
                programRepo, enrollmentRepo, sessionRepo,
                instructorRepo, attendanceRepo, reviewRepo, certificateRepo);
        ReflectionTestUtils.setField(service, "jdbc", jdbc);
        ReflectionTestUtils.setField(service, "notifications", notifications);
        ReflectionTestUtils.setField(service, "qrSecret", "test-academy-hmac-secret");
    }

    private UserPrincipal actor(long userId, long communityId, String... roles) {
        return new UserPrincipal(
                userId,
                "user" + userId + "@mana.test",
                "secret",
                java.util.Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList(),
                null,
                communityId
        );
    }

    @Test
    void signedTimedQrTokensVerifySignatureExpiryRejectManualAndPreventDuplicates() {
        UserPrincipal learner = actor(101L, 5L, "ROLE_RESIDENT");
        AcademyProgram prog = AcademyProgram.builder()
                .id(10L).communityId(5L).instructorId(202L).title("Python Workshop")
                .category("TECH").maxSeats(20).fee(BigDecimal.ZERO).status("OPEN").build();
        AcademyEnrollment enr = new AcademyEnrollment();
        enr.setId(55L);
        enr.setProgramId(10L);
        enr.setUserId(101L);
        enr.setUserName("Asha Verma");
        enr.setStatus("CONFIRMED");
        AcademyProgramSession s1 = AcademyProgramSession.builder().id(301L).programId(10L).sessionOrder(1).title("S1").qrCheckInToken("LEGACY").build();

        when(enrollmentRepo.findById(55L)).thenReturn(Optional.of(enr));
        when(programRepo.findByIdAndCommunityId(10L, 5L)).thenReturn(Optional.of(prog));
        when(sessionRepo.findByProgramIdOrderBySessionOrderAsc(10L)).thenReturn(List.of(s1));

        // 1. Issue signed timed QR token
        Map<String, Object> issued = service.issueEnrollmentQrToken(55L, learner, 301L);
        String signedToken = String.valueOf(issued.get("token"));
        assertThat(signedToken).startsWith("ACAD1.55.301.");
        assertThat(issued.get("ttlSeconds")).isEqualTo(900L);

        // 2. Reject static "MANUAL" token
        assertThatThrownBy(() -> service.checkInByToken(learner, Map.of("enrollmentId", 55L, "token", "MANUAL")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // 3. Reject tampered HMAC signature
        String tampered = signedToken.substring(0, signedToken.length() - 4) + "beef";
        assertThatThrownBy(() -> service.checkInByToken(learner, Map.of("token", tampered)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        // 4. Reject expired token (410 GONE)
        long expiredEpoch = Instant.now().getEpochSecond() - 60;
        String expiredCore = "ACAD1.55.301." + expiredEpoch;
        String expiredSig = ReflectionTestUtils.invokeMethod(service, "hmacSha256Hex", expiredCore);
        assertThatThrownBy(() -> service.checkInByToken(learner, Map.of("token", expiredCore + "." + expiredSig)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.GONE));

        // 5. Valid check-in succeeds once
        when(attendanceRepo.findFirstByEnrollmentIdAndSessionIdOrderByIdDesc(55L, 301L)).thenReturn(Optional.empty());
        when(attendanceRepo.save(any())).thenAnswer(inv -> {
            AcademyAttendance a = inv.getArgument(0);
            a.setId(900L);
            return a;
        });
        when(attendanceRepo.countByEnrollmentIdAndStatus(55L, "PRESENT")).thenReturn(1L);
        Map<String, Object> checkedIn = service.checkInByToken(learner, Map.of("token", signedToken));
        assertThat(checkedIn.get("success")).isEqualTo(true);

        // 6. Duplicate check-in on same session is blocked with 409 CONFLICT
        AcademyAttendance existing = new AcademyAttendance();
        existing.setId(900L);
        existing.setStatus("PRESENT");
        existing.setCheckInTime(LocalDateTime.now());
        when(attendanceRepo.findFirstByEnrollmentIdAndSessionIdOrderByIdDesc(55L, 301L)).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> service.checkInByToken(learner, Map.of("token", signedToken)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void instructorApprovalLogsHistoryAndSendsNotificationAndSessionToggleTargetsExactSession() {
        UserPrincipal admin = actor(1L, 5L, "ROLE_COMMUNITY_ADMIN");
        AcademyInstructor instr = AcademyInstructor.builder()
                .id(77L).communityId(5L).userId(88L).fullName("Priya Nair").status("APPLIED").build();
        when(instructorRepo.findByIdAndCommunityId(77L, 5L)).thenReturn(Optional.of(instr));
        when(instructorRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> approved = service.updateInstructorStatus(77L, admin, "APPROVED", null);
        assertThat(approved.get("status")).isEqualTo("APPROVED");
        verify(jdbc).update(contains("INSERT INTO academy_instructor_approval_history"),
                eq(77L), eq(5L), eq("APPLIED"), eq("APPROVED"), isNull(), eq(1L));
        verify(notifications).orchestrate(any(UnifiedNotificationRequest.class));

        // Roster toggle against explicit sessionId = 302L (not session 0)
        AcademyProgram prog = AcademyProgram.builder()
                .id(10L).communityId(5L).instructorId(1L).title("Piano").category("MUSIC").maxSeats(10).status("OPEN").build();
        AcademyEnrollment enr = new AcademyEnrollment();
        enr.setId(55L); enr.setProgramId(10L); enr.setUserId(101L); enr.setStatus("CONFIRMED");
        AcademyProgramSession s1 = AcademyProgramSession.builder().id(301L).programId(10L).sessionOrder(1).title("S1").build();
        AcademyProgramSession s2 = AcademyProgramSession.builder().id(302L).programId(10L).sessionOrder(2).title("S2").build();
        when(enrollmentRepo.findById(55L)).thenReturn(Optional.of(enr));
        when(programRepo.findByIdAndCommunityId(10L, 5L)).thenReturn(Optional.of(prog));
        when(sessionRepo.findByProgramIdOrderBySessionOrderAsc(10L)).thenReturn(List.of(s1, s2));
        when(attendanceRepo.findFirstByEnrollmentIdAndSessionIdOrderByIdDesc(55L, 302L)).thenReturn(Optional.empty());
        when(attendanceRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> toggled = service.toggleAttendeeAttendance(55L, admin, 302L);
        assertThat(toggled.get("checkedInToday")).isEqualTo(true);
        assertThat(toggled.get("sessionId")).isEqualTo("302");
    }

    @Test
    void enrollUsesPessimisticLockRejectsOversellAndUniqueViolation() {
        UserPrincipal learner = actor(101L, 5L, "ROLE_RESIDENT");
        AcademyProgram fullProg = AcademyProgram.builder()
                .id(10L).communityId(5L).maxSeats(1).enrolledCount(1).fee(BigDecimal.ZERO).status("OPEN").build();
        when(programRepo.findForUpdateByIdAndCommunityId(10L, 5L)).thenReturn(Optional.of(fullProg));
        when(enrollmentRepo.findByProgramIdAndUserId(10L, 101L)).thenReturn(Optional.empty());
        when(enrollmentRepo.countByProgramIdAndStatusNot(10L, "CANCELLED")).thenReturn(1L);

        assertThatThrownBy(() -> service.enroll(10L, learner, Map.of()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        AcademyProgram openProg = AcademyProgram.builder()
                .id(11L).communityId(5L).maxSeats(5).enrolledCount(0).fee(BigDecimal.ZERO).status("OPEN").build();
        when(programRepo.findForUpdateByIdAndCommunityId(11L, 5L)).thenReturn(Optional.of(openProg));
        when(enrollmentRepo.findByProgramIdAndUserId(11L, 101L)).thenReturn(Optional.empty());
        when(enrollmentRepo.countByProgramIdAndStatusNot(11L, "CANCELLED")).thenReturn(0L);
        when(enrollmentRepo.save(any())).thenThrow(new DataIntegrityViolationException("uq_academy_enrollment"));

        assertThatThrownBy(() -> service.enroll(11L, learner, Map.of()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }
}
