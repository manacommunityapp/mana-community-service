package com.manacommunity.api.academy;

import com.manacommunity.api.academy.session.entity.AcademySession;
import com.manacommunity.api.academy.session.entity.AcademySessionEnrollment;
import com.manacommunity.api.academy.session.repository.AcademySessionEnrollmentRepository;
import com.manacommunity.api.academy.session.repository.AcademySessionRepository;
import com.manacommunity.api.academy.session.service.AcademySessionService;
import com.manacommunity.api.education.service.EducationPaymentGatewayAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AcademySessionServiceTest {

    @Mock
    private AcademySessionRepository sessionRepo;
    @Mock
    private AcademySessionEnrollmentRepository enrollmentRepo;

    private AcademySessionService service;

    @BeforeEach
    void setUp() {
        service = new AcademySessionService(sessionRepo, enrollmentRepo);
    }

    @Test
    void paidSessionRequiresPaymentReferenceOrVerifiedGatewayOrder() {
        AcademySession paid = AcademySession.builder()
                .id(12L)
                .communityId(1L)
                .status("PUBLISHED")
                .maxSeats(20)
                .enrolledCount(3)
                .price(new BigDecimal("499.00"))
                .build();
        when(sessionRepo.findForUpdateByIdAndCommunityId(12L, 1L)).thenReturn(Optional.of(paid));

        ResponseStatusException missingPay = catchThrowableOfType(
                () -> service.enroll(12L, 42L, 1L),
                ResponseStatusException.class);
        assertThat(missingPay.getStatusCode()).isEqualTo(HttpStatus.PAYMENT_REQUIRED);
    }

    @Test
    void paidSessionVerifiesGatewayOrderAndMarksEnrollmentPaid() {
        AcademySession paid = AcademySession.builder()
                .id(12L)
                .communityId(1L)
                .status("PUBLISHED")
                .maxSeats(20)
                .enrolledCount(3)
                .price(new BigDecimal("499.00"))
                .build();
        when(sessionRepo.findForUpdateByIdAndCommunityId(12L, 1L)).thenReturn(Optional.of(paid));
        when(enrollmentRepo.existsBySessionIdAndStudentId(12L, 42L)).thenReturn(false);

        EducationPaymentGatewayAdapter gw = mock(EducationPaymentGatewayAdapter.class);
        when(gw.verifyGatewayPayment("CASHFREE", "CF_SESS_1", "CF_PAY_9", "sig"))
                .thenReturn("CASHFREE:CF_SESS_1:CF_PAY_9");
        ReflectionTestUtils.setField(service, "paymentGatewayAdapter", gw);

        when(enrollmentRepo.save(any(AcademySessionEnrollment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(sessionRepo.save(any(AcademySession.class))).thenAnswer(inv -> inv.getArgument(0));

        AcademySessionEnrollment saved = service.enroll(12L, 42L, 1L, Map.of(
                "gatewayProvider", "CASHFREE",
                "gatewayOrderId", "CF_SESS_1",
                "gatewayPaymentId", "CF_PAY_9",
                "gatewaySignature", "sig"
        ));

        assertThat(saved.getPaymentStatus()).isEqualTo("PAID");
        assertThat(saved.getPaymentRef()).isEqualTo("CASHFREE:CF_SESS_1:CF_PAY_9");
        assertThat(paid.getEnrolledCount()).isEqualTo(4);
    }
}
