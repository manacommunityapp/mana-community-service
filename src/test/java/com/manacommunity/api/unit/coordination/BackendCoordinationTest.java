package com.manacommunity.api.unit.coordination;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.communityops.pass.DigitalPass;
import com.manacommunity.api.communityops.pass.DigitalPassRepository;
import com.manacommunity.api.communityops.pass.PassStatus;
import com.manacommunity.api.communityops.pass.PassType;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.diagnostics.PushNotificationDiagnosticsService;
import com.manacommunity.api.notification.entity.DeviceToken;
import com.manacommunity.api.notification.matrix.IntercomMatrixDtos.FamilyResolutionRaceRequest;
import com.manacommunity.api.notification.matrix.IntercomMatrixDtos.FamilyResolutionRaceResult;
import com.manacommunity.api.notification.matrix.IntercomMatrixService;
import com.manacommunity.api.notification.repository.DeviceTokenRepository;
import com.manacommunity.api.payments.controller.UnifiedPaymentOrderController;
import com.manacommunity.api.payments.dto.CashfreeOrderResponse;
import com.manacommunity.api.payments.dto.CreatePaymentOrderRequest;
import com.manacommunity.api.payments.dto.UnifiedPaymentOrderResponse;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.service.PayablePricing;
import com.manacommunity.api.payments.service.RazorpayPaymentService;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.schoolbus.entity.RegisteredChild;
import com.manacommunity.api.schoolbus.repository.BusTripLogRepository;
import com.manacommunity.api.schoolbus.repository.RegisteredChildRepository;
import com.manacommunity.api.sync.GateOfflineDevice;
import com.manacommunity.api.sync.GateOfflineDeviceRepository;
import com.manacommunity.api.sync.GateOfflineSecurityService;
import com.manacommunity.api.sync.GateEntryAuditRepository;
import com.manacommunity.api.sync.dto.SyncDtos.SignedGateRosterBundle;
import com.manacommunity.api.telephony.cascade.service.AdaptiveCallCascadeStateMachineImpl;
import com.manacommunity.api.telephony.intercom.model.ForkedDeviceDto;
import com.manacommunity.api.telephony.intercom.service.VoipSignalingOrchestratorImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorAuditLogRepository;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BackendCoordinationTest {

    @Mock private GateOfflineDeviceRepository deviceRepository;
    @Mock private GateEntryAuditRepository auditRepository;
    @Mock private CommunityRepository communityRepository;
    @Mock private VisitorPassRepository visitorPassRepository;
    @Mock private VisitorAuditLogRepository visitorAuditLogRepository;
    @Mock private DigitalPassRepository digitalPassRepository;
    @Mock private RegisteredChildRepository registeredChildRepository;
    @Mock private BusTripLogRepository busTripLogRepository;

    @Mock private UnifiedPaymentOrderService orderService;
    @Mock private PaymentOrderRepository orderRepository;
    @Mock private ObjectProvider<CashfreePaymentService> cashfreeProvider;
    @Mock private ObjectProvider<RazorpayPaymentService> razorpayProvider;
    @Mock private CashfreePaymentService cashfreePaymentService;
    @Mock private PayablePricing pricing;
    @Mock private AppUserRepository appUserRepository;
    @Mock private DeviceTokenRepository deviceTokenRepository;

    @Test
    void gateRosterEmitsSignatureVersion2CoveringAllEntriesAndRevokedCodes() {
        Community community = new Community();
        community.setId(5L);
        community.setName("Horizon Palms");

        GateOfflineDevice device = GateOfflineDevice.builder()
                .community(community)
                .deviceId("tablet-west-1")
                .gateName("West Gate")
                .signingSecret("00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff")
                .rosterVersion(3L)
                .status("ACTIVE")
                .lastSeq(0L)
                .build();

        VisitorPass approved = VisitorPass.builder()
                .id(101L)
                .passCode("VP-APPROVED")
                .visitorName("Rohan Mehta")
                .flatNumber("B-402")
                .status(VisitorPass.PassStatus.APPROVED)
                .createdAt(LocalDateTime.of(2026, 12, 14, 9, 0))
                .expectedAt(LocalDateTime.of(2026, 12, 14, 10, 0))
                .build();
        VisitorPass cancelled = VisitorPass.builder()
                .id(102L)
                .passCode("VP-REVOKED-B")
                .visitorName("Blocked Guest")
                .status(VisitorPass.PassStatus.CANCELLED)
                .build();
        VisitorPass rejected = VisitorPass.builder()
                .id(103L)
                .passCode("VP-REVOKED-A")
                .visitorName("Rejected Guest")
                .status(VisitorPass.PassStatus.REJECTED)
                .build();

        DigitalPass digital = DigitalPass.builder()
                .id(201L)
                .communityId(5L)
                .passType(PassType.DELIVERY)
                .token("DP-551")
                .visitorName("Swiggy Partner")
                .flatNumber("B-402")
                .status(PassStatus.ACTIVE)
                .validFrom(Instant.parse("2026-12-14T04:00:00Z"))
                .validUntil(Instant.parse("2026-12-14T16:00:00Z"))
                .build();

        RegisteredChild child = RegisteredChild.builder()
                .id(301L)
                .name("Aarav")
                .stopName("West Club")
                .busId(9L)
                .status("ACTIVE")
                .community(community)
                .build();

        when(deviceRepository.findByCommunityIdAndDeviceId(5L, "tablet-west-1"))
                .thenReturn(Optional.of(device));
        when(visitorPassRepository.findByCommunityIdOrderByCreatedAtDesc(5L))
                .thenReturn(List.of(approved, cancelled, rejected));
        when(digitalPassRepository.findByCommunityIdAndStatusAndValidUntilAfter(eq(5L), eq(PassStatus.ACTIVE), any()))
                .thenReturn(List.of(digital));
        when(registeredChildRepository.findByCommunityIdAndStatus(5L, "ACTIVE"))
                .thenReturn(List.of(child));

        GateOfflineSecurityService svc = new GateOfflineSecurityService(
                deviceRepository,
                auditRepository,
                communityRepository,
                visitorPassRepository,
                visitorAuditLogRepository,
                digitalPassRepository,
                registeredChildRepository,
                busTripLogRepository,
                new ObjectMapper()
        );

        SignedGateRosterBundle bundle = svc.getSignedRoster(5L, "tablet-west-1");
        assertEquals(2, bundle.getSignatureVersion());
        assertEquals(3, bundle.getEntries().size());
        assertEquals(List.of("VP-REVOKED-B", "VP-REVOKED-A"), bundle.getRevokedPassCodes());

        // Exact v2 canonical format expected by mobile offlineGateEngine
        String canonical = GateOfflineSecurityService.buildRosterCanonicalV2(
                bundle.getCommunityId(),
                bundle.getDeviceId(),
                bundle.getRosterVersion(),
                bundle.getServerEpochMs(),
                bundle.getEntries(),
                bundle.getRevokedPassCodes()
        );
        assertEquals(
                GateOfflineSecurityService.hmacSha256(bundle.getSigningSecret(), canonical),
                bundle.getBundleSignature()
        );

        // Tampering any entry field invalidates the v2 signature
        bundle.getEntries().get(0).setFlatOrStop("A-999");
        String tamperedCanonical = GateOfflineSecurityService.buildRosterCanonicalV2(
                bundle.getCommunityId(),
                bundle.getDeviceId(),
                bundle.getRosterVersion(),
                bundle.getServerEpochMs(),
                bundle.getEntries(),
                bundle.getRevokedPassCodes()
        );
        assertNotEquals(
                GateOfflineSecurityService.hmacSha256(bundle.getSigningSecret(), tamperedCanonical),
                bundle.getBundleSignature()
        );
    }

    @Test
    void unifiedPaymentOrderControllerEnforcesHeaderIdempotencyAndActiveOrderReuse() {
        UnifiedPaymentOrderController controller = new UnifiedPaymentOrderController(
                orderService,
                orderRepository,
                cashfreeProvider,
                razorpayProvider,
                pricing,
                appUserRepository
        );

        UserPrincipal principal = new UserPrincipal(
                77L,
                "resident@mana.test",
                "pw",
                List.of(new SimpleGrantedAuthority("ROLE_USER")),
                null,
                5L
        );

        AppUser payer = new AppUser();
        payer.setId(77L);

        when(pricing.supports(PaymentReferenceType.AMENITY_BOOKING)).thenReturn(true);
        when(pricing.priceForPayer(PaymentReferenceType.AMENITY_BOOKING, 900L, 5L, 77L))
                .thenReturn(new BigDecimal("1200.00"));

        // 1) Client omits both body key and header -> active PENDING order is reused instead of duplicate creation
        PaymentOrder existingPending = PaymentOrder.builder()
                .id(88L)
                .communityId(5L)
                .payerUserId(77L)
                .idempotencyKey("u77-prev-attempt")
                .gateway(PaymentGateway.CASHFREE)
                .gatewayOrderId("MANA-88")
                .referenceType(PaymentReferenceType.AMENITY_BOOKING)
                .referenceId(900L)
                .amount(new BigDecimal("1200.00"))
                .grossAmount(new BigDecimal("1200.00"))
                .convenienceFeeAmount(BigDecimal.ZERO)
                .currency("INR")
                .status(PaymentOrderStatus.PENDING)
                .refundedAmount(BigDecimal.ZERO)
                .build();

        when(orderRepository.findFirstByCommunityIdAndPayerUserIdAndReferenceTypeAndReferenceIdAndGatewayAndStatusInOrderByIdDesc(
                eq(5L), eq(77L), eq(PaymentReferenceType.AMENITY_BOOKING), eq(900L),
                eq(PaymentGateway.CASHFREE), anyCollection()))
                .thenReturn(Optional.of(existingPending));
        when(appUserRepository.findById(77L)).thenReturn(Optional.of(payer));
        when(cashfreeProvider.getIfAvailable()).thenReturn(cashfreePaymentService);
        when(cashfreePaymentService.getUserOrder("MANA-88", payer)).thenReturn(
                CashfreeOrderResponse.builder()
                        .paymentSessionId("session_reopened")
                        .appId("TEST_CF_APP_ID")
                        .build()
        );

        CreatePaymentOrderRequest tamperedRetry = CreatePaymentOrderRequest.builder()
                .communityId(5L)
                .gateway(PaymentGateway.CASHFREE)
                .referenceType(PaymentReferenceType.AMENITY_BOOKING)
                .referenceId(900L)
                .amount(new BigDecimal("1.00")) // tampered client amount ignored
                .build();

        ResponseEntity<UnifiedPaymentOrderResponse> reusedResp =
                controller.createOrder(tamperedRetry, null, principal);

        assertEquals(new BigDecimal("1200.00"), tamperedRetry.getAmount());
        assertEquals("session_reopened", reusedResp.getBody().getPaymentSessionId());
        assertEquals("TEST_CF_APP_ID", reusedResp.getBody().getGatewayAppId());
        verify(orderService, never()).createOrder(any());

        // 2) Client passes Idempotency-Key header without body field -> forwarded scoped as u77-<header>
        CreatePaymentOrderRequest withHeader = CreatePaymentOrderRequest.builder()
                .communityId(5L)
                .gateway(PaymentGateway.MANA_PAY)
                .referenceType(PaymentReferenceType.AMENITY_BOOKING)
                .referenceId(901L)
                .amount(new BigDecimal("5.00"))
                .build();
        when(pricing.priceForPayer(PaymentReferenceType.AMENITY_BOOKING, 901L, 5L, 77L))
                .thenReturn(new BigDecimal("450.00"));
        when(orderService.createOrder(any())).thenAnswer(inv -> {
            CreatePaymentOrderRequest reqArg = inv.getArgument(0);
            return PaymentOrder.builder()
                    .id(89L)
                    .communityId(reqArg.getCommunityId())
                    .idempotencyKey(reqArg.getIdempotencyKey())
                    .gateway(reqArg.getGateway())
                    .referenceType(reqArg.getReferenceType())
                    .referenceId(reqArg.getReferenceId())
                    .amount(reqArg.getAmount())
                    .grossAmount(reqArg.getAmount())
                    .convenienceFeeAmount(BigDecimal.ZERO)
                    .currency("INR")
                    .status(PaymentOrderStatus.SUCCESS)
                    .refundedAmount(BigDecimal.ZERO)
                    .build();
        });

        ResponseEntity<UnifiedPaymentOrderResponse> headerResp =
                controller.createOrder(withHeader, "idem-key-123", principal);
        assertEquals("u77-idem-key-123", headerResp.getBody().getIdempotencyKey());
        assertEquals(new BigDecimal("450.00"), headerResp.getBody().getAmount());
    }

    @Test
    void intercomMatrixResolvesRegisteredFlatDevicesAndRequiresTwoForRealRace() {
        IntercomMatrixService matrixService = new IntercomMatrixService(
                new VoipSignalingOrchestratorImpl(),
                new AdaptiveCallCascadeStateMachineImpl(),
                new PushNotificationDiagnosticsService()
        );
        matrixService.setAppUserRepository(appUserRepository);
        matrixService.setDeviceTokenRepository(deviceTokenRepository);

        AppUser wife = new AppUser();
        wife.setId(11L);
        wife.setFullName("Ananya");
        wife.setIsActive(true);

        AppUser husband = new AppUser();
        husband.setId(12L);
        husband.setFullName("Karthik");
        husband.setIsActive(true);

        when(appUserRepository.findByCommunityIdAndFlatNoQuery(5L, "B-902"))
                .thenReturn(List.of(wife, husband));
        when(deviceTokenRepository.findByUserIdAndIsActiveTrue(11L))
                .thenReturn(List.of(DeviceToken.builder().id(101L).userId(11L).platform("IOS").token("secret-apns").isActive(true).build()));
        when(deviceTokenRepository.findByUserIdAndIsActiveTrue(12L))
                .thenReturn(List.of(DeviceToken.builder().id(102L).userId(12L).platform("ANDROID").token("secret-fcm").isActive(true).build()));

        List<ForkedDeviceDto> registered = matrixService.resolveFlatDevices(5L, "B-902");
        assertEquals(2, registered.size());
        assertEquals("REG-DEV-101", registered.get(0).getDeviceId());
        assertEquals(ForkedDeviceDto.Platform.IOS, registered.get(0).getPlatform());
        assertNull(registered.get(0).getPushToken());

        // Real registered-device race without fixture deviceIds
        FamilyResolutionRaceResult realRace = matrixService.executeConcurrentFamilyRace(
                FamilyResolutionRaceRequest.builder()
                        .communityId(5L)
                        .flatNumber("B-902")
                        .visitorName("Delivery Partner")
                        .useRegisteredDevices(true)
                        .build()
        );
        assertTrue(realRace.isUsedRegisteredDevices());
        assertTrue(List.of("REG-DEV-101", "REG-DEV-102").contains(realRace.getWinningDeviceId()));
        assertTrue(realRace.isSecondAttemptRejected());
        assertEquals(0, realRace.getStillRingingDeviceCount());
        assertEquals(2, realRace.getParticipantDevices().size());

        // Fewer than 2 registered devices fails clearly rather than silently substituting fixtures
        when(deviceTokenRepository.findByUserIdAndIsActiveTrue(12L)).thenReturn(List.of());
        assertThrows(IllegalStateException.class, () -> matrixService.executeConcurrentFamilyRace(
                FamilyResolutionRaceRequest.builder()
                        .communityId(5L)
                        .flatNumber("B-902")
                        .visitorName("Delivery Partner")
                        .useRegisteredDevices(true)
                        .build()
        ));
    }
}
