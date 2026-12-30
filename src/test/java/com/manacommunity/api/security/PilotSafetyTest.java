package com.manacommunity.api.security;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.events.service.EventService;
import com.manacommunity.api.events.controller.EventController;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.cfbos.integrations.controller.PaymentWebhookReconciliationController;
import com.manacommunity.api.cfbos.integrations.service.PaymentWebhookReconciliationService;
import com.manacommunity.api.commerce.core.repository.CommerceWalletRepository;
import com.manacommunity.api.dailyhelp.ranking.DomesticHelpRankingController;
import com.manacommunity.api.dailyhelp.ranking.DomesticHelpRankingService;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finops.controller.FinOpsController;
import com.manacommunity.api.fm.ops.FmOpsDashboardController;
import com.manacommunity.api.fm.ops.FmOpsDashboardService;
import com.manacommunity.api.food.entity.OrderRefund;
import com.manacommunity.api.food.repository.OrderRefundRepository;
import com.manacommunity.api.food.service.OrderRefundService;
import com.manacommunity.api.gate.controller.SecurityAlertController;
import com.manacommunity.api.gate.repository.SecurityAlertRepository;
import com.manacommunity.api.homeservices.controller.StaffTaskController;
import com.manacommunity.api.homeservices.model.DomesticStaff;
import com.manacommunity.api.homeservices.model.StaffTask;
import com.manacommunity.api.homeservices.repository.DomesticStaffRepository;
import com.manacommunity.api.homeservices.service.StaffHouseholdService;
import com.manacommunity.api.homeservices.service.StaffTaskService;
import com.manacommunity.api.localization.controller.LocalizationVoiceController;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.opsresilience.controller.OpsResilienceController;
import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.controller.CashfreePaymentController;
import com.manacommunity.api.payments.dto.CashfreeRefundRequest;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.serviceplatform.analytics.controller.PlatformAnalyticsController;
import com.manacommunity.api.serviceplatform.analytics.service.PlatformAnalyticsService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerMapping;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** What has to hold before a real society uses the app: money, held features, and other societies' records. */
class PilotSafetyTest {

    private static final long OURS = 7L;
    private static final long THEIRS = 8L;

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private static UserPrincipal signIn(String role) {
        UserPrincipal user = new UserPrincipal(50L, "p@x.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role)), null, OURS);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
        return user;
    }

    // ── Features waiting for a sign-off ──────────────────────────────────────

    private static void ask(MockEnvironment settings, String method, String pattern) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, pattern);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
        new HeldFeatureGuard(settings).preHandle(request, new MockHttpServletResponse(), new Object());
    }

    @Test
    @DisplayName("a held feature refuses everyone until its setting is on")
    void heldUntilSwitchedOn() {
        signIn("SUPER_ADMIN");
        for (HeldFeatureGuard.Held held : HeldFeatureGuard.HELD) {
            assertThatThrownBy(() -> ask(new MockEnvironment(), "POST", held.path())).as(held.path())
                    .isInstanceOfSatisfying(ResponseStatusException.class,
                            e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_IMPLEMENTED));
            assertThatCode(() -> ask(new MockEnvironment().withProperty(held.setting(), "true"), "POST", held.path()))
                    .doesNotThrowAnyException();
        }
        assertThatThrownBy(() -> ask(new MockEnvironment(), "POST", "/api/v1/kitty-ledger/cycles/{cycleId}/disburse"))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @DisplayName("records stay readable, a mandate can be cancelled and a dispute raised while held")
    void whatStaysOpen() {
        MockEnvironment off = new MockEnvironment();
        assertThatCode(() -> {
            ask(off, "GET", "/api/v1/kitty-ledger/cycles/{cycleId}/statement");
            ask(off, "DELETE", "/api/payments/auto-debit/mandate");
            ask(off, "PUT", "/api/payments/mandates/{id}/cancel");
            ask(off, "POST", "/api/v1/kitty-ledger/circles/{circleId}/disputes");
        }).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("every held address is a real one, so renaming it cannot quietly release it")
    void heldAddressesExist() throws Exception {
        Set<String> addresses = new HashSet<>();
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        for (String area : List.of("socialcircle", "payment", "payments", "fresh.city")) {
            for (var found : scanner.findCandidateComponents("com.manacommunity.api." + area)) {
                Class<?> type = Class.forName(found.getBeanClassName());
                RequestMapping base = AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
                for (Method method : type.getDeclaredMethods()) {
                    RequestMapping own = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                    if (own == null) continue;
                    for (String b : base == null ? new String[]{""} : base.path()) {
                        for (String p : own.path().length == 0 ? new String[]{""} : own.path()) addresses.add(b + p);
                    }
                }
            }
        }
        for (HeldFeatureGuard.Held held : HeldFeatureGuard.HELD) {
            assertThat(addresses).as(held.path())
                    .anyMatch(a -> held.andBelow() ? a.startsWith(held.path() + "/") : a.equals(held.path()));
        }
    }

    // ── Money ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("a Cashfree refund takes the finance office of the society that was paid")
    void cashfreeRefund() {
        CashfreePaymentService payments = mock(CashfreePaymentService.class);
        when(payments.societyOf("OURS")).thenReturn(OURS);
        when(payments.societyOf("THEIRS")).thenReturn(THEIRS);
        CashfreePaymentController controller = new CashfreePaymentController(payments, mock(LoggedInUserService.class));
        CashfreeRefundRequest request = new CashfreeRefundRequest(BigDecimal.TEN, "x");

        UserPrincipal resident = signIn("USER");
        assertThatThrownBy(() -> controller.initiateRefund("OURS", request, resident))
                .isInstanceOf(ResponseStatusException.class);
        UserPrincipal treasurer = signIn("TREASURER");
        assertThatThrownBy(() -> controller.initiateRefund("THEIRS", request, treasurer))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.adminInitiateRefund("THEIRS", request, treasurer))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(payments, never()).initiateRefund(any(), any(), any());

        controller.initiateRefund("OURS", request, treasurer);
        verify(payments).initiateRefund("OURS", BigDecimal.TEN, "x");
    }

    @Test
    @DisplayName("asking for a small food refund does not credit the wallet")
    void foodRefundWaitsForReview() {
        OrderRefundRepository refunds = mock(OrderRefundRepository.class);
        when(refunds.save(any())).thenAnswer(i -> i.getArgument(0));
        CommerceWalletRepository wallets = mock(CommerceWalletRepository.class);
        OrderRefundService service = new OrderRefundService(refunds);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "walletRepository", wallets);

        OrderRefund asked = service.requestRefund(OURS, 1L, "FOOD", 50L, OrderRefund.RefundTrigger.OUT_OF_STOCK,
                new BigDecimal("199"), null, null);
        assertThat(asked.getStatus()).isEqualTo(OrderRefund.RefundStatus.INITIATED);
        assertThatThrownBy(() -> service.requestRefund(OURS, 1L, "FOOD", 50L, OrderRefund.RefundTrigger.OUT_OF_STOCK,
                new BigDecimal("-5"), null, null)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(wallets);

        signIn("FOOD_OS_ADMIN");
        when(refunds.findById(9L)).thenReturn(Optional.of(OrderRefund.builder().communityId(THEIRS).build()));
        assertThatThrownBy(() -> service.processRefund(9L, 50L, true, null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("a payment notice signed with the sample secret from the public code is refused")
    void sampleSecretIsNoSecret() throws Exception {
        String sample = "placeholder_webhook_secret";
        String body = "{\"event\":\"payment.captured\"}";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(sample.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));

        RazorpayProperties razorpay = new RazorpayProperties();
        razorpay.setWebhookSecret(sample);
        PaymentWebhookReconciliationService service = mock(PaymentWebhookReconciliationService.class);
        var controller = new PaymentWebhookReconciliationController(service, razorpay, new ObjectMapper());
        assertThat(controller.handleRazorpay(body, signature).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(service);

        CashfreeProperties cashfree = new CashfreeProperties();
        cashfree.setWebhookSecret("TEST_WEBHOOK_SECRET_PLACEHOLDER");
        assertThat(cashfree.hasWebhookSecret()).isFalse();
        cashfree.setWebhookSecret("a-real-one");
        assertThat(cashfree.hasWebhookSecret()).isTrue();
    }

    // ── Other societies ──────────────────────────────────────────────────────

    @Test
    @DisplayName("naming another society is refused, naming one's own is not")
    void otherSocietiesAreClosed() {
        UserPrincipal admin = signIn("COMMUNITY_ADMIN");
        StaffTaskController tasks = new StaffTaskController(mock(StaffTaskService.class));
        SecurityAlertController alerts = new SecurityAlertController(mock(SecurityAlertRepository.class));
        FinOpsController costs = new FinOpsController(
                mock(com.manacommunity.api.finops.service.CostAwareDeliveryRouterService.class),
                mock(com.manacommunity.api.finops.service.FinOpsStorageService.class));
        OpsResilienceController ops = new OpsResilienceController(
                mock(com.manacommunity.api.opsresilience.service.GuardExpressCheckinService.class),
                mock(com.manacommunity.api.opsresilience.service.TenantAccountingConfigService.class),
                mock(com.manacommunity.api.opsresilience.service.BlamelessPostmortemService.class));
        LocalizationVoiceController voice = new LocalizationVoiceController(
                mock(com.manacommunity.api.localization.service.OtaLocalizationService.class),
                mock(com.manacommunity.api.localization.service.VoiceGateEntryService.class));
        PlatformAnalyticsController analytics = new PlatformAnalyticsController(mock(PlatformAnalyticsService.class));
        DomesticHelpRankingController helpers = new DomesticHelpRankingController(mock(DomesticHelpRankingService.class));
        FmOpsDashboardController facilities = new FmOpsDashboardController(mock(FmOpsDashboardService.class));

        for (long society : new long[]{THEIRS, OURS}) {
            Map<String, ThrowingCallable> asks = new LinkedHashMap<>();
            asks.put("task", () -> tasks.updateStatus(1L, society, StaffTask.TaskStatus.COMPLETED, admin));
            asks.put("alerts", () -> alerts.listAlerts(society, null, 0, 10));
            asks.put("alert count", () -> alerts.openAlertCount(society));
            asks.put("alert costs", () -> costs.listEvents(society));
            asks.put("storage", () -> costs.getStorageSummary(society));
            asks.put("check-ins", () -> ops.listPendingOverrides(society));
            asks.put("voice entries", () -> voice.listVoiceEntries(society));
            asks.put("services", () -> analytics.getCommunityAnalytics(society));
            asks.put("helpers", () -> helpers.getRecommendations(society, "COOK", "", 5));
            asks.put("facilities", () -> facilities.snapshot(society));
            asks.forEach((name, ask) -> {
                if (society == THEIRS) {
                    assertThatThrownBy(ask).as(name).isInstanceOf(ResourceNotFoundException.class);
                } else {
                    assertThatCode(ask).as(name).doesNotThrowAnyException();
                }
            });
        }
    }

    @Test
    @DisplayName("a resident cannot link a helper of another society to see their details")
    void helperOfAnotherSociety() {
        DomesticStaffRepository staff = mock(DomesticStaffRepository.class);
        Community theirs = new Community();
        theirs.setId(THEIRS);
        DomesticStaff helper = new DomesticStaff();
        helper.setCommunity(theirs);
        when(staff.findById(3L)).thenReturn(Optional.of(helper));
        StaffHouseholdService service = new StaffHouseholdService(null, staff, null, null);
        assertThatThrownBy(() -> service.linkToHousehold(OURS, 3L, 50L, "A-1", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("events: another society's are refused, and a personal account does not get everyone's")
    void eventsOfOtherSocieties() {
        EventService events = mock(EventService.class);
        LoggedInUserService users = mock(LoggedInUserService.class);
        EventController controller = mock(EventController.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "eventService", events);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "loggedInUserService", users);
        UserPrincipal resident = signIn("USER");
        AppUser personal = new AppUser();
        personal.setRole("USER");
        when(users.resolve(resident)).thenReturn(personal);

        assertThat(controller.getAllEvents(null, resident).getBody()).isEmpty();
        assertThat(controller.getUpcomingEvents(null, null, resident).getBody()).isEmpty();
        assertThatThrownBy(() -> controller.getAllEvents(THEIRS, resident)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(events);
        controller.getAllEvents(OURS, resident);
        verify(events).getAllEvents(OURS, null);
    }
}
