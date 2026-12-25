package com.manacommunity.api.audit;

import com.manacommunity.api.controller.CommunityController;
import com.manacommunity.api.devices.adapter.SmartDeviceApiAdapter;
import com.manacommunity.api.devices.entity.SmartDevice;
import com.manacommunity.api.devices.repository.DeviceControlLogRepository;
import com.manacommunity.api.devices.repository.DeviceVisitorOtpRepository;
import com.manacommunity.api.devices.repository.SmartDeviceRepository;
import com.manacommunity.api.devices.service.SmartDeviceService;
import com.manacommunity.api.exception.SmsOtpExpiredException;
import com.manacommunity.api.exception.SmsOtpVerificationException;
import com.manacommunity.api.health.controller.HealthDirectoryApiController;
import com.manacommunity.api.health.entity.HealthAppointment;
import com.manacommunity.api.health.repository.*;
import com.manacommunity.api.health.service.HealthDomainService;
import com.manacommunity.api.media.repository.MediaRepository;
import com.manacommunity.api.notification.dto.SmsOtpVerifyRequest;
import com.manacommunity.api.notification.service.SmsOtpService;
import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.entity.CashfreeOrder;
import com.manacommunity.api.payments.entity.RazorpayOrder;
import com.manacommunity.api.payments.repository.CashfreeOrderRepository;
import com.manacommunity.api.payments.repository.RazorpayOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.service.PaymentAmountResolver;
import com.manacommunity.api.payments.service.RazorpayPaymentService;
import com.manacommunity.api.platform.audit.AuditJournalService;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import com.manacommunity.api.response.CommunityResponse;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.security.RateLimitFilter;
import com.manacommunity.api.service.CommunityBlockConfigService;
import com.manacommunity.api.service.CommunityService;
import com.manacommunity.api.service.PlatformPublicService;
import com.manacommunity.api.storage.FileStorageController;
import com.manacommunity.api.storage.FileStorageService;
import com.manacommunity.api.storage.PresignedUrlRefreshService;
import com.manacommunity.api.storage.repository.StoredFileRepository;
import com.manacommunity.api.telephony.exotel.controller.ExotelWebhookController;
import com.manacommunity.api.telephony.exotel.repository.ExotelCallSessionRepository;
import com.manacommunity.api.telephony.exotel.service.ExotelTelephonyService;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.whatsapp.service.WhatsAppSignatureVerifier;
import com.razorpay.RazorpayClient;
import org.json.JSONObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Audit P0 Security, Tenant Isolation, and Webhook Contract Regression Tests")
class AuditP0SecurityAndContractTest {

    private static UserPrincipal principal(long userId, long communityId, String role) {
        return new UserPrincipal(
                userId,
                "user" + userId + "@example.com",
                "pw",
                List.of(new SimpleGrantedAuthority(role)),
                null,
                communityId
        );
    }

    @Test
    @DisplayName("CommunityController strips inviteCode from public and cross-community listings")
    void communityControllerRedactsInviteCodesByRoleAndTenant() {
        CommunityService communityService = mock(CommunityService.class);
        CommunityController controller = new CommunityController();
        ReflectionTestUtils.setField(controller, "communityService", communityService);
        ReflectionTestUtils.setField(controller, "blockConfigService", mock(CommunityBlockConfigService.class));
        ReflectionTestUtils.setField(controller, "loggedInUserService", mock(LoggedInUserService.class));
        ReflectionTestUtils.setField(controller, "platformPublicService", mock(PlatformPublicService.class));

        when(communityService.getAllCommunities(false)).thenAnswer(inv -> List.of(
                new CommunityResponse(10L, "Green Valley", "APARTMENT", "BLR", "KA", "Whitefield", null, null, true, List.of(), List.of()),
                new CommunityResponse(20L, "Blue Ridge", "APARTMENT", "HYD", "TS", "Gachibowli", null, null, true, List.of(), List.of())
        ));
        when(communityService.getAllCommunities(true)).thenAnswer(inv -> List.of(
                new CommunityResponse(10L, "Green Valley", "APARTMENT", "BLR", "KA", "Whitefield", null, "INV-10", true, List.of(), List.of()),
                new CommunityResponse(20L, "Blue Ridge", "APARTMENT", "HYD", "TS", "Gachibowli", null, "INV-20", true, List.of(), List.of())
        ));

        // Anonymous signup dropdown -> no inviteCode leaked
        List<CommunityResponse> anonList = controller.getCommunities(null, null).getBody();
        assertThat(anonList).hasSize(2);
        assertThat(anonList).allMatch(c -> c.getInviteCode() == null);

        // Community admin for community 10 -> sees INV-10 only, never INV-20
        UserPrincipal admin10 = principal(101L, 10L, "ROLE_COMMUNITY_ADMIN");
        List<CommunityResponse> adminList = controller.getCommunities(null, admin10).getBody();
        assertThat(adminList.get(0).getInviteCode()).isEqualTo("INV-10");
        assertThat(adminList.get(1).getInviteCode()).isNull();

        // Super admin -> sees both
        UserPrincipal superAdmin = principal(1L, 10L, "ROLE_SUPER_ADMIN");
        List<CommunityResponse> superList = controller.getCommunities(null, superAdmin).getBody();
        assertThat(superList.get(0).getInviteCode()).isEqualTo("INV-10");
        assertThat(superList.get(1).getInviteCode()).isEqualTo("INV-20");
    }

    @Test
    @DisplayName("HealthDirectoryApiController rejects unauthenticated calls and cross-tenant IDOR")
    void healthControllerEnforcesAuthenticationAndTenantIsolation() {
        HealthDomainService domainService = mock(HealthDomainService.class);
        HealthDirectoryApiController controller = new HealthDirectoryApiController(domainService);

        UUID randomUuid = UUID.randomUUID();
        assertThatThrownBy(() -> controller.cancelAppointment(null, randomUuid, 1L, Map.of("reason", "test")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.getPatientRecords(null, randomUuid, 1L))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.advanceCareJourneyStage(null, randomUuid, 1L, Map.of("stage", "FOLLOW_UP_SCHEDULED")))
                .isInstanceOf(ResponseStatusException.class);

        // Cross-tenant attempt by user of community 10 requesting tenantId=99
        UserPrincipal user10 = principal(55L, 10L, "ROLE_USER");
        assertThatThrownBy(() -> controller.getPatientRecords(user10, randomUuid, 99L))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.getUpcomingCamps(user10, 99L))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("HealthDomainService blocks cancelling another resident's appointment")
    void healthDomainServiceBlocksOtherUsersAppointmentCancellation() {
        HealthAppointmentRepository apptRepo = mock(HealthAppointmentRepository.class);
        HealthDomainService service = new HealthDomainService(
                mock(HealthProviderRepository.class),
                mock(HealthDoctorRepository.class),
                mock(HealthSpecialtyRepository.class),
                mock(HealthClinicRepository.class),
                mock(HealthQualificationRepository.class),
                mock(HealthRegistrationRepository.class),
                apptRepo,
                mock(HealthPatientRepository.class),
                mock(HealthPatientConsentRepository.class),
                mock(HealthMedicalRecordRepository.class),
                mock(HealthCampRepository.class),
                mock(HealthCampRegistrationRepository.class),
                mock(HealthBenefitUsageRepository.class),
                mock(HealthCareJourneyRepository.class),
                mock(HealthLabHomeCollectionRepository.class),
                mock(HealthMedicineOrderRepository.class),
                mock(HealthAmbulanceBookingRepository.class),
                mock(HealthEmergencyCallbackRepository.class),
                mock(HealthIpdAdmissionRepository.class),
                mock(com.manacommunity.api.emergency.service.MedicalRequestAlert.class)
        );

        UUID apptUuid = UUID.randomUUID();
        HealthAppointment appt = new HealthAppointment();
        appt.setTenantId(10L);
        appt.setBookedByUserId(999L);
        appt.setAppointmentUuid(apptUuid);
        when(apptRepo.findByAppointmentUuid(apptUuid)).thenReturn(Optional.of(appt));

        assertThatThrownBy(() -> service.cancelAppointment(10L, 55L, false, apptUuid, "hijack"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("ExotelTelephonyService fails closed in non-local/non-test profiles and ExotelWebhookController enforces tenant")
    void exotelFailsClosedAndChecksCommunity() {
        ExotelCallSessionRepository repo = mock(ExotelCallSessionRepository.class);
        ExotelTelephonyService service = new ExotelTelephonyService(repo);
        MockEnvironment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        prodEnv.setActiveProfiles("prod");
        ReflectionTestUtils.setField(service, "environment", prodEnv);
        ReflectionTestUtils.setField(service, "webhookToken", "");

        assertThat(service.verifyWebhookToken("")).isFalse();
        assertThat(service.verifyWebhookToken(null)).isFalse();

        ExotelWebhookController controller = new ExotelWebhookController(service);
        UserPrincipal resident10 = principal(10L, 10L, "ROLE_RESIDENT");
        assertThatThrownBy(() -> controller.listCalls(resident10, 99L))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("WhatsAppSignatureVerifier fails closed when verify-token or app-secret is empty")
    void whatsAppVerifierFailsClosedWhenSecretsBlank() {
        WhatsAppSignatureVerifier verifier = new WhatsAppSignatureVerifier("", "");
        assertThat(verifier.verifyChallenge("subscribe", "")).isFalse();
        assertThat(verifier.verifyChallenge("subscribe", "mana-mygate-webhook-token")).isFalse();
        assertThat(verifier.verifySignature("{\"entry\":[]}", "sha256=deadbeef")).isFalse();
    }

    @Test
    @DisplayName("SmsOtpService.verifyOtp preserves failed attempt counters via noRollbackFor")
    void smsOtpServiceVerifyOtpHasNoRollbackForExceptions() throws NoSuchMethodException {
        Method m = SmsOtpService.class.getMethod("verifyOtp", SmsOtpVerifyRequest.class);
        Transactional tx = m.getAnnotation(Transactional.class);
        assertThat(tx).isNotNull();
        assertThat(tx.noRollbackFor()).contains(SmsOtpVerificationException.class, SmsOtpExpiredException.class);
    }

    @Test
    @DisplayName("SmartDeviceService enforces community ownership on device access")
    void smartDeviceServiceBlocksCrossCommunityAccess() {
        SmartDeviceRepository deviceRepo = mock(SmartDeviceRepository.class);
        SmartDeviceService service = new SmartDeviceService(
                deviceRepo,
                mock(DeviceControlLogRepository.class),
                mock(DeviceVisitorOtpRepository.class),
                mock(SmartDeviceApiAdapter.class),
                mock(AuditJournalService.class)
        );
        SmartDevice device = new SmartDevice();
        device.setId(42L);
        device.setCommunityId(1L);
        when(deviceRepo.findById(42L)).thenReturn(Optional.of(device));

        assertThatThrownBy(() -> service.assertCommunityAccess(42L, 2L, false))
                .isInstanceOf(AccessDeniedException.class);
        // Same community or super admin passes
        service.assertCommunityAccess(42L, 1L, false);
        service.assertCommunityAccess(42L, 2L, true);
    }

    @Test
    @DisplayName("FileStorageController wildcard key check fails closed when no media/stored_file row matches")
    void fileStorageControllerFailsClosedForUntrackedKeys() {
        StoredFileRepository storedFileRepo = mock(StoredFileRepository.class);
        MediaRepository mediaRepo = mock(MediaRepository.class);
        LoggedInUserService loggedInUserService = mock(LoggedInUserService.class);
        when(loggedInUserService.resolveContext(any())).thenReturn(
                new LoggedInUserService.ResolvedUser(null, false, 10L)
        );

        FileStorageController controller = new FileStorageController(
                mock(FileStorageService.class),
                storedFileRepo,
                loggedInUserService,
                mock(AppUserRepository.class),
                mock(PresignedUrlRefreshService.class),
                mediaRepo
        );

        Boolean allowed = ReflectionTestUtils.invokeMethod(
                controller,
                "canAccessKey",
                "events/99/gala/A/101/screenshot.png",
                principal(5L, 10L, "ROLE_RESIDENT")
        );
        assertThat(allowed).isFalse();
    }

    @Test
    @DisplayName("Cashfree webhook rejects amount mismatches and accepts PAYMENT_SUCCESS_WEBHOOK cleanly")
    @SuppressWarnings("unchecked")
    void cashfreeWebhookValidatesAmountAndHandlesWebhookSuffix() {
        CashfreeOrderRepository orderRepo = mock(CashfreeOrderRepository.class);
        AuditService auditService = mock(AuditService.class);
        CashfreePaymentService service = new CashfreePaymentService(
                orderRepo,
                new CashfreeProperties(),
                mock(RestTemplate.class),
                auditService,
                null,
                null,
                mock(ApplicationEventPublisher.class),
                mock(DomainEventPublisher.class),
                mock(ObjectProvider.class),
                null,
                mock(PaymentAmountResolver.class)
        );

        CashfreeOrder order = CashfreeOrder.builder()
                .id(7L)
                .manaOrderId("MANA-1001")
                .amount(new BigDecimal("500.00"))
                .status("CREATED")
                .build();
        when(orderRepo.findByManaOrderId("MANA-1001")).thenReturn(Optional.of(order));

        String underpaidPayload = new JSONObject()
                .put("event_time", "2026-12-01T10:00:00Z")
                .put("type", "PAYMENT_SUCCESS_WEBHOOK")
                .put("data", new JSONObject()
                        .put("order", new JSONObject().put("order_id", "MANA-1001").put("order_amount", 500.00))
                        .put("payment", new JSONObject().put("cf_payment_id", "cf_1").put("payment_amount", 10.00).put("payment_group", "upi")))
                .toString();

        service.processPreviouslyVerifiedWebhook(underpaidPayload);
        assertThat(order.getStatus()).isEqualTo("CREATED");

        String exactPayload = new JSONObject()
                .put("event_time", "2026-12-01T10:01:00Z")
                .put("type", "PAYMENT_SUCCESS_WEBHOOK")
                .put("data", new JSONObject()
                        .put("order", new JSONObject().put("order_id", "MANA-1001").put("order_amount", 500.00))
                        .put("payment", new JSONObject().put("cf_payment_id", "cf_2").put("payment_amount", 500.00).put("payment_group", "upi")))
                .toString();

        service.processPreviouslyVerifiedWebhook(exactPayload);
        assertThat(order.getStatus()).isEqualTo("PAID");
        assertThat(order.getWebhookEventId()).contains("_PAYMENT_SUCCESS_WEBHOOK_");
    }

    @Test
    @DisplayName("Razorpay webhook rejects amount mismatches on payment.captured")
    void razorpayWebhookRejectsAmountMismatch() {
        RazorpayOrderRepository orderRepo = mock(RazorpayOrderRepository.class);
        RazorpayPaymentService service = new RazorpayPaymentService(
                orderRepo,
                new RazorpayProperties(),
                mock(RazorpayClient.class),
                mock(AuditService.class),
                mock(ApplicationEventPublisher.class),
                mock(DomainEventPublisher.class),
                mock(PaymentAmountResolver.class)
        );

        RazorpayOrder order = RazorpayOrder.builder()
                .id(9L)
                .razorpayOrderId("order_rzp_1")
                .amount(new BigDecimal("500.00"))
                .status("CREATED")
                .build();
        when(orderRepo.findByRazorpayOrderId("order_rzp_1")).thenReturn(Optional.of(order));

        JSONObject capturedEvent = new JSONObject()
                .put("payload", new JSONObject()
                        .put("payment", new JSONObject()
                                .put("entity", new JSONObject()
                                        .put("id", "pay_1")
                                        .put("order_id", "order_rzp_1")
                                        .put("amount", 1000)))); // 10.00 INR instead of 500.00 INR

        ReflectionTestUtils.invokeMethod(service, "handlePaymentCaptured", capturedEvent, "evt_rzp_1");
        assertThat(order.getStatus()).isEqualTo("CREATED");
        verify(orderRepo, never()).save(any());
    }

    @Test
    @DisplayName("RateLimitFilter resolves rightmost trusted proxy client IP instead of spoofable leftmost header")
    void rateLimitFilterUsesRightmostForwardedIp() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 1, true);
        List<Integer> statuses = new java.util.ArrayList<>();
        // A new leftmost value each time must not buy a new allowance.
        for (String spoofed : List.of("1.2.3.4", "5.6.7.8")) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/anything");
            req.addHeader("X-Forwarded-For", spoofed + ", 198.51.100.42");
            req.setRemoteAddr("10.0.0.5");
            org.springframework.mock.web.MockHttpServletResponse res =
                    new org.springframework.mock.web.MockHttpServletResponse();
            filter.doFilter(req, res, (r, s) -> {
            });
            statuses.add(res.getStatus());
        }

        assertThat(statuses).containsExactly(200, 429);
    }
}
