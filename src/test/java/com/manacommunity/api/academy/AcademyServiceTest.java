package com.manacommunity.api.academy;

import com.manacommunity.api.academy.entity.*;
import com.manacommunity.api.academy.repository.*;
import com.manacommunity.api.academy.service.AcademyService;
import com.manacommunity.api.education.service.EducationPaymentGatewayAdapter;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AcademyServiceTest {

    @Mock private AcademyProgramRepository programRepo;
    @Mock private AcademyEnrollmentRepository enrollmentRepo;
    @Mock private AcademyProgramSessionRepository sessionRepo;
    @Mock private AcademyInstructorRepository instructorRepo;
    @Mock private AcademyAttendanceRepository attendanceRepo;
    @Mock private AcademyReviewRepository reviewRepo;
    @Mock private AcademyCertificateRepository certificateRepo;

    private AcademyService service;
    private UserPrincipal resident;
    private UserPrincipal admin;

    @BeforeEach
    void setUp() {
        service = new AcademyService(
                programRepo, enrollmentRepo, sessionRepo,
                instructorRepo, attendanceRepo, reviewRepo, certificateRepo);
        resident = new UserPrincipal(10L, "res@mana.local", "pw",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 1L);
        admin = new UserPrincipal(1L, "admin@mana.local", "pw",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), null, 1L);
    }

    @Test
    void normalizesFrontendAndMobileCategoryAliases() {
        assertThat(AcademyService.normalizeCategory("cat-tech")).isEqualTo("TECH");
        assertThat(AcademyService.normalizeCategory("TECHNOLOGY")).isEqualTo("TECH");
        assertThat(AcademyService.normalizeCategory("CODING")).isEqualTo("TECH");
        assertThat(AcademyService.normalizeCategory("SPORTS")).isEqualTo("SPORTS");
        assertThatThrownBy(() -> AcademyService.normalizeCategory("UNKNOWN_CAT"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void paidProgramRequiresPaymentReferenceAndFreeProgramAssignsSeatAndQrPass() {
        AcademyProgram paid = AcademyProgram.builder()
                .id(5L).communityId(1L).title("Cloud Workshop").category("TECH")
                .status("OPEN").maxSeats(10).enrolledCount(0).fee(new BigDecimal("499.00"))
                .build();
        when(programRepo.findForUpdateByIdAndCommunityId(5L, 1L)).thenReturn(Optional.of(paid));

        assertThatThrownBy(() -> service.enroll(5L, resident, Map.of()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Payment reference or verified gateway payment is required");

        AcademyProgram free = AcademyProgram.builder()
                .id(6L).communityId(1L).title("Sunset Yoga").category("FITNESS")
                .status("OPEN").maxSeats(2).enrolledCount(1).fee(BigDecimal.ZERO)
                .build();
        when(programRepo.findForUpdateByIdAndCommunityId(6L, 1L)).thenReturn(Optional.of(free));
        when(enrollmentRepo.findByProgramIdAndUserId(6L, 10L)).thenReturn(Optional.empty());
        when(enrollmentRepo.countByProgramIdAndStatusNot(6L, "CANCELLED")).thenReturn(1L);
        when(enrollmentRepo.save(any())).thenAnswer(inv -> {
            AcademyEnrollment en = inv.getArgument(0);
            en.setId(99L);
            return en;
        });
        when(sessionRepo.findByProgramIdOrderBySessionOrderAsc(6L)).thenReturn(List.of());
        when(attendanceRepo.findByEnrollmentIdOrderByCheckInTimeDesc(99L)).thenReturn(List.of());
        when(certificateRepo.findByEnrollmentId(99L)).thenReturn(Optional.empty());

        Map<String, Object> enrolled = service.enroll(6L, resident, Map.of("userName", "Ravi"));
        assertThat(enrolled.get("seatNumber")).isEqualTo(2);
        assertThat(enrolled.get("qrPassCode").toString()).startsWith("ACAD-PASS-6-10-");
        assertThat(free.getStatus()).isEqualTo("FULL");
    }

    @Test
    void checkInReviewAndCertificateIssuancePersistRealState() {
        AcademyProgram prog = AcademyProgram.builder()
                .id(8L).communityId(1L).instructorId(1L).instructorName("Coach A")
                .title("Chess Tactics").category("SPORTS").status("OPEN")
                .maxSeats(20).enrolledCount(1).fee(BigDecimal.ZERO)
                .tags("Chess, Strategy")
                .build();
        AcademyEnrollment en = AcademyEnrollment.builder()
                .id(50L).programId(8L).userId(10L).userName("Ravi")
                .flatNumber("B-102").seatNumber(1).qrPassCode("ACAD-PASS-8-10-ABC")
                .status("ATTENDED").attendanceCount(1)
                .build();

        when(programRepo.findByIdAndCommunityId(8L, 1L)).thenReturn(Optional.of(prog));
        when(sessionRepo.findByProgramIdOrderBySessionOrderAsc(8L)).thenReturn(List.of());
        when(enrollmentRepo.findById(50L)).thenReturn(Optional.of(en));
        when(attendanceRepo.save(any())).thenAnswer(inv -> {
            AcademyAttendance a = inv.getArgument(0);
            a.setId(77L);
            return a;
        });
        when(attendanceRepo.countByEnrollmentIdAndStatus(50L, "PRESENT")).thenReturn(1L);

        Map<String, Object> issuedToken = service.issueEnrollmentQrToken(50L, resident, null);
        Map<String, Object> checkIn = service.checkInByToken(resident, Map.of("token", issuedToken.get("token")));
        assertThat(checkIn.get("success")).isEqualTo(true);

        when(reviewRepo.findByProgramIdAndUserId(8L, 10L)).thenReturn(Optional.empty());
        when(reviewRepo.save(any())).thenAnswer(inv -> {
            AcademyReview r = inv.getArgument(0);
            r.setId(33L);
            return r;
        });
        when(reviewRepo.findByProgramIdOrderByCreatedAtDesc(8L)).thenReturn(List.of(
                AcademyReview.builder().overallRating(4).build(),
                AcademyReview.builder().overallRating(5).build()
        ));
        when(instructorRepo.findByCommunityIdAndUserId(1L, 1L)).thenReturn(Optional.empty());

        Map<String, Object> rev = service.submitReview(8L, resident, Map.of("overallRating", 4, "reviewComment", "Great"));
        assertThat(rev.get("overallRating")).isEqualTo(4);
        assertThat(prog.getAverageRating()).isEqualByComparingTo("4.50");
        assertThat(prog.getReviewCount()).isEqualTo(2);

        when(enrollmentRepo.findByProgramIdOrderByEnrolledAtAsc(8L)).thenReturn(List.of(en));
        when(certificateRepo.findByEnrollmentId(50L)).thenReturn(Optional.empty());
        when(certificateRepo.save(any())).thenAnswer(inv -> {
            AcademyCertificate c = inv.getArgument(0);
            c.setId(101L);
            return c;
        });

        List<Map<String, Object>> certs = service.issueProgramCertificates(8L, admin);
        assertThat(certs).hasSize(1);
        assertThat(certs.get(0).get("verificationHash").toString()).hasSize(64);
        assertThat(en.getStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void sharedPaymentGatewayAdapterSupportsPaidProgramOrderAndVerifiedEnroll() {
        EducationPaymentGatewayAdapter gatewayAdapter = mock(EducationPaymentGatewayAdapter.class);
        ReflectionTestUtils.setField(service, "paymentGatewayAdapter", gatewayAdapter);

        AcademyProgram paid = AcademyProgram.builder()
                .id(15L).communityId(1L).title("Robotics Camp").category("KIDS")
                .status("OPEN").maxSeats(10).enrolledCount(0).fee(new BigDecimal("999.00"))
                .build();
        when(programRepo.findByIdAndCommunityId(15L, 1L)).thenReturn(Optional.of(paid));
        when(enrollmentRepo.findByProgramIdAndUserId(15L, 10L)).thenReturn(Optional.empty());
        when(enrollmentRepo.countByProgramIdAndStatusNot(15L, "CANCELLED")).thenReturn(0L);
        when(gatewayAdapter.createOrder(eq(1L), eq(0L), eq(15L), eq(10L), any(), any(), eq(new BigDecimal("999.00")), eq("CASHFREE")))
                .thenReturn(new EducationPaymentGatewayAdapter.GatewayOrderResult("CASHFREE", "CF-ORD-1", "SESS-1", null, "SANDBOX"));

        Map<String, Object> order = service.createProgramPaymentOrder(15L, resident, "CASHFREE");
        assertThat(order.get("gatewayOrderId")).isEqualTo("CF-ORD-1");
        assertThat(order.get("provider")).isEqualTo("CASHFREE");

        when(programRepo.findForUpdateByIdAndCommunityId(15L, 1L)).thenReturn(Optional.of(paid));
        when(gatewayAdapter.verifyGatewayPayment("CASHFREE", "CF-ORD-1", "CF-PAY-1", null)).thenReturn("CF-PAY-1");
        when(enrollmentRepo.save(any())).thenAnswer(inv -> {
            AcademyEnrollment en = inv.getArgument(0);
            en.setId(201L);
            return en;
        });
        when(sessionRepo.findByProgramIdOrderBySessionOrderAsc(15L)).thenReturn(List.of());
        when(attendanceRepo.findByEnrollmentIdOrderByCheckInTimeDesc(201L)).thenReturn(List.of());
        when(certificateRepo.findByEnrollmentId(201L)).thenReturn(Optional.empty());

        Map<String, Object> enrolled = service.enroll(15L, resident, Map.of(
                "gatewayProvider", "CASHFREE",
                "gatewayOrderId", "CF-ORD-1",
                "gatewayPaymentId", "CF-PAY-1"
        ));
        assertThat(enrolled.get("paymentStatus")).isEqualTo("PAID");
    }
}
