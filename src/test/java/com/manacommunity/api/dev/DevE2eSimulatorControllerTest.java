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

    @Test
    @DisplayName("Dev simulator activates owner bank mandate, runs ANPR/wearables/campus device punch, and seeds Fresh test city")
    void simulatorCoversHeldPartnerAndHardwareFlows() {
        var env = new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.launch.kitty-ledger-enabled", "true")
                .withProperty("app.launch.bank-mandates-enabled", "true")
                .withProperty("app.launch.fresh-new-city-enabled", "true")
                .withProperty("app.bbps.enabled", "true")
                .withProperty("app.recharge.enabled", "true");
        var mandateRepo = mock(com.manacommunity.api.payment.repository.BankMandateRepository.class);
        var anprService = mock(com.manacommunity.api.parking.anpr.service.AnprGateService.class);
        var healthService = mock(com.manacommunity.api.healthguard.service.HealthDataService.class);
        var freshCityService = mock(com.manacommunity.api.fresh.city.service.FreshCityService.class);
        var campusService = mock(com.manacommunity.api.education.service.EducationCampusService.class);

        DevE2eSimulatorController fullController = new DevE2eSimulatorController(
                walletEngine, orderService, orderRepo, userRepo, runRepo, invoiceRepo, lineItemRepo,
                env, mandateRepo, anprService, healthService, freshCityService, campusService);

        UserPrincipal resident = new UserPrincipal(
                232L, "qa.resident@example.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 1L);
        UserPrincipal admin = new UserPrincipal(
                233L, "qa.community.admin@example.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_COMMUNITY_ADMIN")), null, 1L);

        var statusBody = fullController.status().getBody();
        assertThat(statusBody).containsKey("launchSwitches");
        @SuppressWarnings("unchecked")
        var switches = (java.util.Map<String, Object>) statusBody.get("launchSwitches");
        assertThat(switches).containsEntry("kittyLedgerEnabled", true)
                .containsEntry("bankMandatesEnabled", true)
                .containsEntry("freshNewCityEnabled", true);

        // #28 Bank mandate activation
        var owner = AppUser.builder().id(232L).build();
        var pendingMandate = com.manacommunity.api.payment.entity.BankMandate.builder()
                .id(77L).user(owner).status("PENDING_VERIFICATION").mandateRef("MND-TEST").build();
        when(mandateRepo.findById(77L)).thenReturn(Optional.of(pendingMandate));
        when(mandateRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        assertThat(fullController.activateBankMandate(77L, resident).getBody()).containsEntry("status", "ACTIVE");

        // #13 ANPR webhook simulation
        when(anprService.processWebhook(eq(1L), any())).thenReturn(
                new com.manacommunity.api.parking.anpr.dto.AnprWebhookResponse(
                        11L, "TS09DEV001",
                        com.manacommunity.api.parking.anpr.entity.AnprGateEvent.BarrierAction.OPEN,
                        "QA Resident", "Simulated open"));
        assertThat(fullController.simulateAnprPlateEvent(
                new DevE2eSimulatorController.AnprSimulationRequest(1L, "GATE_1", "ENTRY", "ts09 dev 001", 0.99),
                admin).getBody().plateNumber()).isEqualTo("TS09DEV001");

        // #45 Wearable observation simulation
        when(healthService.getConsents(232L)).thenReturn(List.of());
        when(healthService.saveObservations(eq(232L), any())).thenReturn(1);
        assertThat(fullController.simulateWearableSync(
                new DevE2eSimulatorController.WearableSimulationRequest(null, "FITBIT", "HEART_RATE", new BigDecimal("162"), "bpm"),
                resident).getBody()).containsEntry("ingestedCount", 1);
        verify(healthService).saveConsents(eq(232L), any());

        // #34 / #35 Fresh new city idempotent seed
        when(freshCityService.getAllActiveCities()).thenReturn(List.of());
        when(freshCityService.launchNewCity(eq("CHANDA_NAGAR_DEV"), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(com.manacommunity.api.fresh.city.dto.CityDto.builder().id(5L).code("CHANDA_NAGAR_DEV").name("Chanda Nagar (Dev Pilot)").build());
        assertThat(fullController.seedFreshTestCity(null, admin).getBody().getCode()).isEqualTo("CHANDA_NAGAR_DEV");

        // #42 Campus biometric/RFID punch simulation
        when(campusService.registerDevice(eq(admin), eq(9L), any())).thenReturn(java.util.Map.of("deviceSecret", "sec-1"));
        when(campusService.registerCredential(eq(admin), eq(9L), eq(100L), any())).thenReturn(java.util.Map.of("id", 1L));
        when(campusService.ingestDeviceEvent(eq(9L), any(), eq("sec-1"), any())).thenReturn(java.util.Map.of("eventType", "IN"));
        assertThat(fullController.simulateEducationCampusPunch(
                new DevE2eSimulatorController.CampusDevicePunchRequest(9L, 2L, 100L, "RFID", "IN"),
                admin).getBody()).containsEntry("eventType", "IN");

        // Smart device Dev sandbox adapter
        var devAdapter = new com.manacommunity.api.devices.adapter.DevSandboxSmartDeviceAdapter();
        var device = new com.manacommunity.api.devices.entity.SmartDevice();
        device.setId(5L);
        device.setDeviceType("SMARTFI_METER");
        device.setVendor("DevSandbox");
        assertThat(devAdapter.execute(device, "STATUS").result()).isEqualTo("SUCCESS");
    }
}
