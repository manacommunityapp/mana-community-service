package com.manacommunity.api.payments;

import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.food.entity.FoodOrder;
import com.manacommunity.api.food.repository.FoodGroceryOrderRepository;
import com.manacommunity.api.food.repository.FoodOrderRepository;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.health.repository.HealthDoctorRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.controller.UnifiedPaymentOrderController;
import com.manacommunity.api.payments.dto.CreatePaymentOrderRequest;
import com.manacommunity.api.payments.dto.InitiateManaPayRequest;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.PayablePricing;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import com.manacommunity.api.trip.repository.TripBookingRepository;
import com.manacommunity.api.trip.repository.TripRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentAmountAuthorityTest {

    private final FoodOrderRepository foodOrders = mock(FoodOrderRepository.class);
    private final PaymentOrderRepository ledger = mock(PaymentOrderRepository.class);
    private final PayablePricing pricing = new PayablePricing(mock(EventBookingRegistrationRepository.class),
            mock(ResourceBookingRepository.class), mock(HealthAppointmentRepository.class),
            mock(HealthDoctorRepository.class), foodOrders, mock(FoodGroceryOrderRepository.class),
            mock(CommerceOrderRepository.class), mock(TripBookingRepository.class), mock(TripRepository.class), ledger);
    private final UnifiedPaymentOrderService orderService = mock(UnifiedPaymentOrderService.class);
    @SuppressWarnings("unchecked")
    private final org.springframework.beans.factory.ObjectProvider<com.manacommunity.api.payments.service.CashfreePaymentService> cashfreeProvider =
            mock(org.springframework.beans.factory.ObjectProvider.class);
    @SuppressWarnings("unchecked")
    private final org.springframework.beans.factory.ObjectProvider<com.manacommunity.api.payments.service.RazorpayPaymentService> razorpayProvider =
            mock(org.springframework.beans.factory.ObjectProvider.class);
    private final com.manacommunity.api.payments.service.CashfreePaymentService cashfree =
            mock(com.manacommunity.api.payments.service.CashfreePaymentService.class);
    private final com.manacommunity.api.user.repository.AppUserRepository users =
            mock(com.manacommunity.api.user.repository.AppUserRepository.class);
    private final UnifiedPaymentOrderController controller = new UnifiedPaymentOrderController(
            orderService, ledger, cashfreeProvider, razorpayProvider, pricing, users);

    @BeforeEach
    void foodOrderOfMemberTen() {
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(1L);
        AppUser owner = mock(AppUser.class);
        when(owner.getId()).thenReturn(10L);
        FoodOrder order = FoodOrder.builder().user(owner).community(community)
                .totalAmount(new BigDecimal("500.00")).paymentStatus(FoodOrder.PaymentStatus.PENDING).build();
        when(foodOrders.findById(7L)).thenReturn(Optional.of(order));
    }

    private static UserPrincipal member(long id) {
        return new UserPrincipal(id, "m@x.test", "", List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 1L);
    }

    private static CreatePaymentOrderRequest request(PaymentReferenceType type, String amount) {
        return CreatePaymentOrderRequest.builder().communityId(1L).gateway(PaymentGateway.MANA_PAY)
                .referenceType(type).referenceId(7L).amount(new BigDecimal(amount)).build();
    }

    private static PaymentOrder paid(String amount, PaymentOrderStatus status) {
        return PaymentOrder.builder().id(3L).communityId(1L).payerUserId(10L).referenceId(7L)
                .referenceType(PaymentReferenceType.FOOD_ORDER).amount(new BigDecimal(amount))
                .refundedAmount(BigDecimal.ZERO).status(status).build();
    }

    @Test
    @DisplayName("an underpriced order is raised at the record's price")
    void underpricedOrderIsRepriced() {
        CreatePaymentOrderRequest request = request(PaymentReferenceType.FOOD_ORDER, "1.00");
        when(orderService.createOrder(any())).thenReturn(paid("500.00", PaymentOrderStatus.INITIATED));

        controller.createOrder(request, member(10));

        assertThat(request.getAmount()).isEqualByComparingTo("500.00");
        assertThat(request.getPayerUserId()).isEqualTo(10L);
    }

    @Test
    @DisplayName("another member's record and unpriced types are refused")
    void foreignRecordAndUnpricedTypes() {
        assertThatThrownBy(() -> controller.createOrder(request(PaymentReferenceType.FOOD_ORDER, "500.00"), member(11)))
                .isInstanceOf(AccessDeniedException.class);
        for (PaymentReferenceType type : new PaymentReferenceType[]{PaymentReferenceType.SPORTS_REGISTRATION,
                PaymentReferenceType.HOME_SERVICE, PaymentReferenceType.BBPS_BILL, PaymentReferenceType.MANUAL}) {
            assertThatThrownBy(() -> controller.createOrder(request(type, "1.00"), member(10)))
                    .isInstanceOf(ResponseStatusException.class);
        }
        verify(orderService, never()).createOrder(any());
    }

    @Test
    @DisplayName("only the payer can start the wallet debit")
    void onlyPayerStartsWallet() {
        when(ledger.findById(3L)).thenReturn(Optional.of(paid("500.00", PaymentOrderStatus.INITIATED)));

        InitiateManaPayRequest start = new InitiateManaPayRequest();
        start.setOrderId(3L);

        assertThatThrownBy(() -> controller.initiateManaPayPayment(start, member(11)))
                .isInstanceOf(ResponseStatusException.class);
        verify(orderService, never()).initiateManaPayOrder(any());
    }

    @Test
    @DisplayName("a record counts as covered only when successful payments reach its price")
    void coverage() {
        PaymentOrder short1 = paid("1.00", PaymentOrderStatus.SUCCESS);
        when(ledger.findByReferenceTypeAndReferenceId(PaymentReferenceType.FOOD_ORDER, 7L))
                .thenReturn(List.of(short1, paid("999.00", PaymentOrderStatus.FAILED)));
        assertThat(pricing.covered(short1)).isFalse();

        when(ledger.findByReferenceTypeAndReferenceId(PaymentReferenceType.FOOD_ORDER, 7L))
                .thenReturn(List.of(short1, paid("499.00", PaymentOrderStatus.SUCCESS)));
        assertThat(pricing.covered(short1)).isTrue();
    }

    @Test
    @DisplayName("an event numbered from another table does not match a ledger order with the same id")
    void eventMustNameTheOrder() {
        PaymentOrder order = paid("500.00", PaymentOrderStatus.SUCCESS);
        order.setIdempotencyKey("u10-abc");
        order.setGatewayOrderId("mana-pay-ref-1");

        assertThat(event("cashfree-order-77").refersTo(order)).isFalse();
        assertThat(event(null).refersTo(order)).isFalse();
        assertThat(event("mana-pay-ref-1").refersTo(order)).isTrue();
        assertThat(event("u10-abc").refersTo(order)).isTrue();
    }

    private static GatewayPaymentCapturedEvent event(String gatewayOrderId) {
        return new GatewayPaymentCapturedEvent(GatewayPaymentCapturedEvent.Gateway.CASHFREE,
                gatewayOrderId, "pay", BigDecimal.ONE, "INR", "n", 3L);
    }

    private PaymentOrder cardOrder(PaymentOrderStatus status, String gatewayOrderId) {
        return PaymentOrder.builder().id(3L).communityId(1L).payerUserId(10L).referenceId(7L)
                .referenceType(PaymentReferenceType.FOOD_ORDER).gateway(PaymentGateway.CASHFREE)
                .idempotencyKey("u10-k").amount(new BigDecimal("500.00")).grossAmount(new BigDecimal("500.00"))
                .refundedAmount(BigDecimal.ZERO).status(status).gatewayOrderId(gatewayOrderId).build();
    }

    @Test
    @DisplayName("a card order is raised at Cashfree and the app gets the session to open checkout with")
    void cardOrderIsOpenedAtTheGateway() {
        AppUser payer = mock(AppUser.class);
        Community community = mock(Community.class);
        when(payer.getCommunity()).thenReturn(community);
        when(users.findById(10L)).thenReturn(Optional.of(payer));
        when(cashfreeProvider.getIfAvailable()).thenReturn(cashfree);
        PaymentOrder fresh = cardOrder(PaymentOrderStatus.INITIATED, null);
        PaymentOrder bound = cardOrder(PaymentOrderStatus.PENDING, "MANA-P3-1");
        when(orderService.createOrder(any())).thenReturn(fresh);
        when(orderService.initiateWithFailover(any(), any())).thenAnswer(inv ->
                ((java.util.function.Function<PaymentOrder, PaymentOrder>) inv.getArgument(1)).apply(inv.getArgument(0)));
        com.manacommunity.api.payments.dto.CashfreeOrderResponse created =
                com.manacommunity.api.payments.dto.CashfreeOrderResponse.builder()
                        .manaOrderId("MANA-P3-1").paymentSessionId("session_abc").appId("app-1").build();
        when(cashfree.createForLedgerOrder(fresh, payer, community, null)).thenReturn(created);
        when(orderService.bindGatewayOrder(3L, PaymentGateway.CASHFREE, "MANA-P3-1")).thenReturn(bound);

        CreatePaymentOrderRequest req = request(PaymentReferenceType.FOOD_ORDER, "1.00");
        req.setGateway(PaymentGateway.CASHFREE);
        var body = controller.createOrder(req, member(10)).getBody();

        assertThat(body.getGatewayOrderId()).isEqualTo("MANA-P3-1");
        assertThat(body.getPaymentSessionId()).isEqualTo("session_abc");
        assertThat(body.getGatewayAppId()).isEqualTo("app-1");
        assertThat(body.getStatus()).isEqualTo(PaymentOrderStatus.PENDING);
    }

    @Test
    @DisplayName("sending the same card order again reopens the gateway order instead of raising another")
    void repeatedRequestReopensTheSameGatewayOrder() {
        AppUser payer = mock(AppUser.class);
        when(users.findById(10L)).thenReturn(Optional.of(payer));
        when(cashfreeProvider.getIfAvailable()).thenReturn(cashfree);
        when(orderService.createOrder(any())).thenReturn(cardOrder(PaymentOrderStatus.PENDING, "MANA-P3-1"));
        when(cashfree.getUserOrder("MANA-P3-1", payer)).thenReturn(
                com.manacommunity.api.payments.dto.CashfreeOrderResponse.builder()
                        .paymentSessionId("session_abc").appId("app-1").build());

        CreatePaymentOrderRequest req = request(PaymentReferenceType.FOOD_ORDER, "1.00");
        req.setGateway(PaymentGateway.CASHFREE);
        var body = controller.createOrder(req, member(10)).getBody();

        assertThat(body.getPaymentSessionId()).isEqualTo("session_abc");
        verify(cashfree, never()).createForLedgerOrder(any(), any(), any(), any());
        verify(orderService, never()).initiateWithFailover(any(), any());
    }

    @Test
    @DisplayName("a wallet order is not sent to any gateway")
    void walletOrderIsLeftAlone() {
        when(orderService.createOrder(any())).thenReturn(paid("500.00", PaymentOrderStatus.INITIATED));
        controller.createOrder(request(PaymentReferenceType.FOOD_ORDER, "500.00"), member(10));
        verify(orderService, never()).initiateWithFailover(any(), any());
    }

    @Test
    @DisplayName("PaymentAmountResolver delegates PayablePricing types with server pricing and owner isolation")
    void gatewayResolverDelegatesToPayablePricing() {
        var resolver = new com.manacommunity.api.payments.service.PaymentAmountResolver(
                mock(com.manacommunity.api.groupbuying.repository.GroupBuyOrderRepository.class),
                mock(CommerceOrderRepository.class),
                mock(com.manacommunity.api.payments.repository.CashfreeOrderRepository.class),
                mock(com.manacommunity.api.mobility.repository.MobilityTripRepository.class),
                mock(com.manacommunity.api.mobility.repository.MobilityCarpoolBookingRepository.class));
        resolver.setPayablePricing(pricing);

        var resolved = resolver.resolve("FOOD_ORDER", 7L, 1L, 10L, new BigDecimal("1.00"));
        assertThat(resolved.referenceType()).isEqualTo("FOOD_ORDER");
        assertThat(resolved.amount()).isEqualByComparingTo("500.00");
        assertThat(resolved.serverDerived()).isTrue();

        assertThatThrownBy(() -> resolver.resolve("FOOD_ORDER", 7L, 1L, 11L, new BigDecimal("500.00")))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> resolver.resolve("MANUAL", 7L, 1L, 10L, new BigDecimal("10.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("SPORTS_REGISTRATION enforces SportsEvent.registrationFee server-side when set and rejects cross-community access")
    void sportsRegistrationServerPricingAndIsolation() {
        var sportsRepo = mock(com.manacommunity.api.sports.repository.SportsEventRepository.class);
        Community ownCommunity = mock(Community.class);
        when(ownCommunity.getId()).thenReturn(1L);
        Community otherCommunity = mock(Community.class);
        when(otherCommunity.getId()).thenReturn(2L);

        var paidEvent = com.manacommunity.api.sports.model.SportsEvent.builder()
                .id(55L).name("Premier Badminton").community(ownCommunity)
                .registrationFee(new BigDecimal("350.00")).build();
        when(sportsRepo.findById(55L)).thenReturn(Optional.of(paidEvent));

        var foreignEvent = com.manacommunity.api.sports.model.SportsEvent.builder()
                .id(56L).name("Other Society Cup").community(otherCommunity)
                .registrationFee(new BigDecimal("200.00")).build();
        when(sportsRepo.findById(56L)).thenReturn(Optional.of(foreignEvent));

        var unpricedEvent = com.manacommunity.api.sports.model.SportsEvent.builder()
                .id(57L).name("Adhoc Friendly").community(ownCommunity)
                .registrationFee(null).build();
        when(sportsRepo.findById(57L)).thenReturn(Optional.of(unpricedEvent));

        var resolver = new com.manacommunity.api.payments.service.PaymentAmountResolver(
                mock(com.manacommunity.api.groupbuying.repository.GroupBuyOrderRepository.class),
                mock(CommerceOrderRepository.class),
                mock(com.manacommunity.api.payments.repository.CashfreeOrderRepository.class),
                mock(com.manacommunity.api.mobility.repository.MobilityTripRepository.class),
                mock(com.manacommunity.api.mobility.repository.MobilityCarpoolBookingRepository.class));
        resolver.setPayablePricing(pricing);
        resolver.setSportsEventRepository(sportsRepo);

        var paidResolved = resolver.resolve("SPORTS_REGISTRATION", 55L, 1L, 10L, new BigDecimal("1.00"));
        assertThat(paidResolved.amount()).isEqualByComparingTo("350.00");
        assertThat(paidResolved.serverDerived()).isTrue();

        assertThatThrownBy(() -> resolver.resolve("SPORTS_REGISTRATION", 56L, 1L, 10L, new BigDecimal("200.00")))
                .isInstanceOf(AccessDeniedException.class);

        var unpricedResolved = resolver.resolve("SPORTS_REGISTRATION", 57L, 1L, 10L, new BigDecimal("150.00"));
        assertThat(unpricedResolved.amount()).isEqualByComparingTo("150.00");
        assertThat(unpricedResolved.serverDerived()).isFalse();
    }

    @Test
    @DisplayName("a payer cannot refund their own payment; the finance office can")
    void payerCannotRefundThemselves() {
        when(ledger.findById(3L)).thenReturn(Optional.of(paid("500.00", PaymentOrderStatus.SUCCESS)));
        var body = new com.manacommunity.api.payments.dto.InitiateRefundRequest();
        body.setAmount(new BigDecimal("500.00"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> controller.initiateRefund(3L, body, member(10)))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        org.mockito.Mockito.verify(orderService, org.mockito.Mockito.never()).initiateRefund(any(), any());

        when(orderService.initiateRefund(any(), any())).thenReturn(paid("500.00", PaymentOrderStatus.REFUND_PENDING));
        controller.initiateRefund(3L, body, new UserPrincipal(11L, "t@x.test", "",
                List.of(new SimpleGrantedAuthority("ROLE_TREASURER"), new SimpleGrantedAuthority("ROLE_ADMIN")), null, 1L));
        org.mockito.Mockito.verify(orderService).initiateRefund(any(), any());
    }
}
