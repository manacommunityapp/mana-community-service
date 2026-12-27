package com.manacommunity.api.platform.openuser;

import com.manacommunity.api.finance.controller.BbpsController;
import com.manacommunity.api.finance.entity.BbpsBillFetch;
import com.manacommunity.api.finance.repository.BbpsBillFetchRepository;
import com.manacommunity.api.payments.config.dto.CheckoutOptionsResponse;
import com.manacommunity.api.payments.config.entity.PlatformPaymentConfig;
import com.manacommunity.api.payments.config.repository.PlatformPaymentConfigRepository;
import com.manacommunity.api.payments.config.service.PaymentConfigService;
import com.manacommunity.api.payments.dto.CreatePaymentOrderRequest;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.exception.PaymentGatewayNotAllowedException;
import com.manacommunity.api.payments.exception.TransactionLimitExceededException;
import com.manacommunity.api.payments.gateway.ManaPayGatewayService;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.PaymentLifecycleStateMachine;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import com.manacommunity.api.repository.CommunitySettingsRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Standalone personal BBPS & platform-scoped payment order tests")
class PersonalBbpsAndPaymentsTest {

    @Test
    @DisplayName("PaymentConfigService enforces platform BBPS flag strictly for BBPS_BILL UPI_DIRECT")
    void platformGatewayGuard_enforcesBbpsFlagAndBlocksNonBbpsUpiDirect() {
        PlatformPaymentConfigRepository platformRepo = mock(PlatformPaymentConfigRepository.class);
        CommunitySettingsRepository settingsRepo = mock(CommunitySettingsRepository.class);
        PaymentConfigService svc = new PaymentConfigService(platformRepo, settingsRepo);

        PlatformPaymentConfig cfg = new PlatformPaymentConfig();
        cfg.setCashfreeEnabled(true);
        cfg.setRazorpayEnabled(false);
        cfg.setManaPayEnabled(true);
        cfg.setBbpsEnabled(true);
        cfg.setDefaultGateway("CASHFREE");
        when(platformRepo.findFirstByOrderByIdAsc()).thenReturn(Optional.of(cfg));

        assertDoesNotThrow(() -> svc.assertPlatformGatewayAllowed("UPI_DIRECT", PaymentReferenceType.BBPS_BILL));
        assertDoesNotThrow(() -> svc.assertPlatformGatewayAllowed("CASHFREE", PaymentReferenceType.FOOD_ORDER));
        assertThrows(PaymentGatewayNotAllowedException.class,
                () -> svc.assertPlatformGatewayAllowed("UPI_DIRECT", PaymentReferenceType.MARKETPLACE_ORDER));
        assertThrows(PaymentGatewayNotAllowedException.class,
                () -> svc.assertPlatformGatewayAllowed("RAZORPAY", PaymentReferenceType.FOOD_ORDER));

        cfg.setBbpsEnabled(false);
        assertThrows(PaymentGatewayNotAllowedException.class,
                () -> svc.assertPlatformGatewayAllowed("UPI_DIRECT", PaymentReferenceType.BBPS_BILL));

        CheckoutOptionsResponse opts = svc.getPlatformCheckoutOptions();
        assertFalse(opts.isManualPaymentEnabled());
        assertTrue(opts.getGatewayOptions().contains("CASHFREE"));
    }

    @Test
    @DisplayName("UnifiedPaymentOrderService handles personal orders (communityId=null) with payer, gateway, and limit guards")
    void unifiedPaymentOrder_supportsPersonalOrdersSafely() {
        PaymentOrderRepository orderRepo = mock(PaymentOrderRepository.class);
        PaymentConfigService configSvc = mock(PaymentConfigService.class);
        UnifiedPaymentOrderService svc = new UnifiedPaymentOrderService(
                orderRepo,
                mock(PaymentLifecycleStateMachine.class),
                mock(ApplicationEventPublisher.class),
                mock(DomainEventPublisher.class),
                configSvc,
                mock(ManaPayGatewayService.class),
                mock(CommunitySettingsRepository.class)
        );

        // Missing payerUserId rejected
        assertThrows(IllegalArgumentException.class, () -> svc.createOrder(CreatePaymentOrderRequest.builder()
                .communityId(null).gateway(PaymentGateway.UPI_DIRECT)
                .referenceType(PaymentReferenceType.BBPS_BILL).referenceId(0L)
                .idempotencyKey("k1").amount(new BigDecimal("100.00")).build()));

        // MANUAL rejected without community
        assertThrows(IllegalArgumentException.class, () -> svc.createOrder(CreatePaymentOrderRequest.builder()
                .communityId(null).payerUserId(99L).gateway(PaymentGateway.MANUAL)
                .referenceType(PaymentReferenceType.BBPS_BILL).referenceId(0L)
                .idempotencyKey("k2").amount(new BigDecimal("100.00")).build()));

        when(configSvc.getPlatformCheckoutOptions()).thenReturn(CheckoutOptionsResponse.builder()
                .gatewayOptions(List.of("CASHFREE"))
                .maxTransactionAmount(new BigDecimal("5000.00"))
                .convenienceFeePercent(new BigDecimal("1.00"))
                .manualPaymentEnabled(false)
                .build());

        // Limit enforced
        assertThrows(TransactionLimitExceededException.class, () -> svc.createOrder(CreatePaymentOrderRequest.builder()
                .communityId(null).payerUserId(99L).gateway(PaymentGateway.UPI_DIRECT)
                .referenceType(PaymentReferenceType.BBPS_BILL).referenceId(0L)
                .idempotencyKey("k3").amount(new BigDecimal("6000.00")).build()));

        // Valid personal order persists with null communityId and platform convenience fee
        when(orderRepo.findByIdempotencyKey("k4")).thenReturn(Optional.empty());
        when(orderRepo.save(any(PaymentOrder.class))).thenAnswer(inv -> {
            PaymentOrder o = inv.getArgument(0);
            o.setId(701L);
            return o;
        });

        PaymentOrder created = svc.createOrder(CreatePaymentOrderRequest.builder()
                .communityId(null).payerUserId(99L).gateway(PaymentGateway.UPI_DIRECT)
                .referenceType(PaymentReferenceType.BBPS_BILL).referenceId(0L)
                .idempotencyKey("k4").amount(new BigDecimal("1000.00")).build());
        assertNull(created.getCommunityId());
        assertEquals(99L, created.getPayerUserId());
        assertEquals(0, new BigDecimal("10.00").compareTo(created.getConvenienceFeeAmount()));
        assertEquals(0, new BigDecimal("1010.00").compareTo(created.getGrossAmount()));
    }

    @Test
    @DisplayName("BbpsController fetch and pay work for standalone user without communityId")
    void bbpsController_supportsStandaloneUser() {
        LoggedInUserService users = mock(LoggedInUserService.class);
        UnifiedPaymentOrderService orders = mock(UnifiedPaymentOrderService.class);
        BbpsBillFetchRepository fetches = mock(BbpsBillFetchRepository.class);
        BbpsController controller = new BbpsController(users, orders, fetches);

        AppUser standalone = new AppUser();
        standalone.setId(99L);
        standalone.setCommunity(null);
        UserPrincipal principal = new UserPrincipal(99L, "open@mana.test", "", List.of(), standalone);
        when(users.resolve(principal)).thenReturn(standalone);

        var fetched = controller.fetchBillAndTrack(new BbpsController.BillFetchRequest("BESCOM", "9123456789"), principal).getBody();
        assertNotNull(fetched);
        verify(fetches).save(argThat(f -> f.getCommunityId() == null && Long.valueOf(99L).equals(f.getUserId())));

        BbpsBillFetch tracked = BbpsBillFetch.builder()
                .id(5L).communityId(null).userId(99L).billNumber(fetched.getBillNumber()).status("FETCHED").build();
        when(fetches.findByBillNumberAndUserIdAndPaymentOrderIdIsNull(fetched.getBillNumber(), 99L))
                .thenReturn(Optional.of(tracked));
        when(orders.createOrder(any())).thenReturn(PaymentOrder.builder()
                .id(801L).idempotencyKey("BBPS-TEST-99").amount(new BigDecimal("500.00")).build());

        var pay = controller.payBill(new BbpsController.BillPayRequest(
                fetched.getBillNumber(), "BESCOM", new BigDecimal("500.00"), "UPI"), principal).getBody();
        assertNotNull(pay);
        assertEquals(801L, pay.getPaymentOrderId());
        assertEquals("PAYMENT_INITIATED", tracked.getStatus());
        verify(fetches, never()).findAll();
    }
}
