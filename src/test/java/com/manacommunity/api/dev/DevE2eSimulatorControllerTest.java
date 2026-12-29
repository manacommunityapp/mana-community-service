package com.manacommunity.api.dev;

import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.entity.CfbosWalletTransaction;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.model.BillingRun;
import com.manacommunity.api.model.BillingRunLineItem;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.repository.BillingRunLineItemRepository;
import com.manacommunity.api.repository.BillingRunRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DevE2eSimulatorControllerTest {

    private final WalletEngine walletEngine = mock(WalletEngine.class);
    private final UnifiedPaymentOrderService orderService = mock(UnifiedPaymentOrderService.class);
    private final PaymentOrderRepository orderRepo = mock(PaymentOrderRepository.class);
    private final AppUserRepository userRepo = mock(AppUserRepository.class);
    private final BillingRunRepository runRepo = mock(BillingRunRepository.class);
    private final InvoiceRepository invoiceRepo = mock(InvoiceRepository.class);
    private final BillingRunLineItemRepository lineItemRepo = mock(BillingRunLineItemRepository.class);

    private final DevE2eSimulatorController controller = new DevE2eSimulatorController(
            walletEngine, orderService, orderRepo, userRepo, runRepo, invoiceRepo, lineItemRepo);

    @Test
    @DisplayName("Simulator and QA runner strictly exclude prod via @Profile")
    void profilesNeverActivateInProd() {
        Profile ctrlProfile = DevE2eSimulatorController.class.getAnnotation(Profile.class);
        Profile runnerProfile = DevQaFixtureRunner.class.getAnnotation(Profile.class);

        assertThat(ctrlProfile).isNotNull();
        assertThat(ctrlProfile.value()).containsExactlyInAnyOrder("dev", "local");
        assertThat(runnerProfile).isNotNull();
        assertThat(runnerProfile.value()).containsExactly("dev");
    }

    @Test
    @DisplayName("Resident can credit own dev wallet and non-admins are blocked from crediting others")
    void walletTopupOwnershipGuard() {
        UserPrincipal resident = new UserPrincipal(
                232L, "qa.resident@example.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 1L);
        when(walletEngine.creditWallet(eq(232L), eq(new BigDecimal("2500.00")),
                eq(WalletTransactionType.TOPUP), eq("DEV_SIMULATOR"), eq(0L), any()))
                .thenReturn(CfbosWalletTransaction.builder().id(9L).balanceAfter(new BigDecimal("12500.00")).build());

        var body = controller.topUpWallet(
                new DevE2eSimulatorController.WalletTopupRequest(new BigDecimal("2500.00"), null, "QA test"),
                resident).getBody();
        assertThat(body).containsEntry("balanceAfter", new BigDecimal("12500.00"));

        assertThatThrownBy(() -> controller.topUpWallet(
                new DevE2eSimulatorController.WalletTopupRequest(new BigDecimal("100.00"), 999L, null),
                resident)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Simulator binds INITIATED order to PENDING and settles to SUCCESS via state machine")
    void settlesInitiatedOrderCleanly() {
        UserPrincipal resident = new UserPrincipal(
                232L, "qa.resident@example.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 1L);
        PaymentOrder initiated = PaymentOrder.builder()
                .id(44L).communityId(1L).payerUserId(232L)
                .gateway(PaymentGateway.CASHFREE).referenceType(PaymentReferenceType.EVENT_REGISTRATION)
                .referenceId(88L).idempotencyKey("k-44").amount(new BigDecimal("500.00"))
                .status(PaymentOrderStatus.INITIATED).build();
        PaymentOrder pending = PaymentOrder.builder()
                .id(44L).communityId(1L).payerUserId(232L)
                .gateway(PaymentGateway.CASHFREE).referenceType(PaymentReferenceType.EVENT_REGISTRATION)
                .referenceId(88L).idempotencyKey("k-44").gatewayOrderId("DEV-GW-44")
                .amount(new BigDecimal("500.00")).status(PaymentOrderStatus.PENDING).build();
        PaymentOrder succeeded = PaymentOrder.builder()
                .id(44L).communityId(1L).payerUserId(232L)
                .gateway(PaymentGateway.CASHFREE).referenceType(PaymentReferenceType.EVENT_REGISTRATION)
                .referenceId(88L).idempotencyKey("k-44").gatewayOrderId("DEV-GW-44")
                .amount(new BigDecimal("500.00")).status(PaymentOrderStatus.SUCCESS).build();

        when(orderRepo.findById(44L)).thenReturn(Optional.of(initiated));
        when(orderService.bindGatewayOrder(44L, PaymentGateway.CASHFREE, "DEV-GW-44")).thenReturn(pending);
        when(orderService.markSuccess(eq("k-44"), any(), eq("DEV-GW-44"))).thenReturn(succeeded);

        var res = controller.settleOrder(44L, new DevE2eSimulatorController.SettleOrderRequest("SUCCESS", null), resident);
        assertThat(res.getBody()).containsEntry("status", "SUCCESS");
        verify(orderService).bindGatewayOrder(44L, PaymentGateway.CASHFREE, "DEV-GW-44");
        verify(orderService).markSuccess(eq("k-44"), any(), eq("DEV-GW-44"));
    }

    @Test
    @DisplayName("Sample invoice builder persists Invoice + itemized BillingRunLineItem")
    void sampleInvoicePersistsLineItem() {
        UserPrincipal resident = new UserPrincipal(
                232L, "qa.resident@example.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 1L);
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(1L);
        AppUser user = AppUser.builder().id(232L).community(community).flatNo("A-101").build();

        when(userRepo.findById(232L)).thenReturn(Optional.of(user));
        when(runRepo.findByCommunityIdAndBillingMonthAndBillingYearAndRunType(any(), any(), any(), eq("MAINTENANCE")))
                .thenReturn(Optional.empty());
        when(runRepo.save(any())).thenAnswer(inv -> {
            BillingRun r = inv.getArgument(0);
            r.setId(10L);
            return r;
        });
        when(invoiceRepo.save(any())).thenAnswer(inv -> {
            Invoice i = inv.getArgument(0);
            i.setId(20L);
            return i;
        });
        when(lineItemRepo.save(any())).thenAnswer(inv -> {
            BillingRunLineItem li = inv.getArgument(0);
            li.setId(30L);
            return li;
        });

        var body = controller.createSampleMaintenanceInvoice(null, resident).getBody();
        assertThat(body).containsEntry("invoiceId", 20L);
        assertThat(body).containsEntry("lineItemId", 30L);
        assertThat((BigDecimal) body.get("totalAmount")).isEqualByComparingTo("3700.00");
    }
}
