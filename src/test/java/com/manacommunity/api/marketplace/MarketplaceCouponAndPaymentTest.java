package com.manacommunity.api.marketplace;

import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.service.CommerceInventoryService;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.food.repository.FoodGroceryOrderRepository;
import com.manacommunity.api.food.repository.FoodOrderRepository;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.health.repository.HealthDoctorRepository;
import com.manacommunity.api.marketplace.dto.MarketCouponDto;
import com.manacommunity.api.marketplace.dto.MarketOrderRequest;
import com.manacommunity.api.marketplace.dto.MarketOrderResponse;
import com.manacommunity.api.marketplace.entity.MarketCoupon;
import com.manacommunity.api.marketplace.entity.MarketListing;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.repository.MarketCouponRepository;
import com.manacommunity.api.marketplace.repository.MarketListingRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderItemRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.marketplace.service.MarketCouponService;
import com.manacommunity.api.marketplace.service.MarketHandoverSecurityService;
import com.manacommunity.api.marketplace.service.MarketInventoryEngine;
import com.manacommunity.api.marketplace.service.MarketOrderService;
import com.manacommunity.api.marketplace.service.MarketplaceSettlementService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.PayablePricing;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import com.manacommunity.api.transactioncore.event.GatewayPaymentFailedEvent;
import com.manacommunity.api.transactioncore.listener.ModulePaymentConfirmationListener;
import com.manacommunity.api.trip.repository.TripBookingRepository;
import com.manacommunity.api.trip.repository.TripRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Marketplace coupons are validated and counted on the server, and listing orders can be paid online. */
class MarketplaceCouponAndPaymentTest {

    // ── Coupons ──────────────────────────────────────────────────────────────────────────

    private final MarketCouponRepository coupons = mock(MarketCouponRepository.class);
    private final MarketCouponService couponService = new MarketCouponService(coupons);

    private static MarketCoupon coupon(MarketCoupon.DiscountType type, String value) {
        return MarketCoupon.builder().id(1L).code("SAVE").description("d").discountType(type)
                .discountValue(new BigDecimal(value))
                .validFrom(LocalDateTime.now().minusDays(1)).validTo(LocalDateTime.now().plusDays(1))
                .timesUsed(0).active(true).build();
    }

    private void given(MarketCoupon c) {
        when(coupons.findByCodeIgnoreCaseAndActiveTrue(anyString())).thenReturn(Optional.of(c));
    }

    @Test
    @DisplayName("a percentage coupon is worth its share of the subtotal, up to its cap")
    void percentageIsCapped() {
        MarketCoupon c = coupon(MarketCoupon.DiscountType.PERCENTAGE, "10");
        c.setMaxDiscountAmount(new BigDecimal("50"));
        given(c);
        assertThat(couponService.validateCoupon("save", new BigDecimal("1000")).getCalculatedDiscount())
                .isEqualByComparingTo("50");
        assertThat(couponService.validateCoupon("save", new BigDecimal("200")).getCalculatedDiscount())
                .isEqualByComparingTo("20");
    }

    @Test
    @DisplayName("a fixed coupon never takes off more than the goods cost")
    void fixedNeverExceedsSubtotal() {
        given(coupon(MarketCoupon.DiscountType.FIXED, "500"));
        assertThat(couponService.validateCoupon("save", new BigDecimal("300")).getCalculatedDiscount())
                .isEqualByComparingTo("300");
    }

    @Test
    @DisplayName("an unknown, expired or used-up code is rejected")
    void badCodesAreRejected() {
        when(coupons.findByCodeIgnoreCaseAndActiveTrue("NOPE")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> couponService.validateCoupon("NOPE", BigDecimal.TEN))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> couponService.validateCoupon("  ", BigDecimal.TEN))
                .isInstanceOf(ResourceNotFoundException.class);

        MarketCoupon expired = coupon(MarketCoupon.DiscountType.FIXED, "10");
        expired.setValidTo(LocalDateTime.now().minusMinutes(1));
        given(expired);
        assertThatThrownBy(() -> couponService.validateCoupon("save", BigDecimal.TEN))
                .isInstanceOf(InvalidInputException.class);

        MarketCoupon usedUp = coupon(MarketCoupon.DiscountType.FIXED, "10");
        usedUp.setUsageLimit(5);
        usedUp.setTimesUsed(5);
        given(usedUp);
        assertThatThrownBy(() -> couponService.validateCoupon("save", BigDecimal.TEN))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("redeeming for an order is refused for another community's coupon and counts no use")
    void otherCommunityCouponIsRefused() {
        Community owner = mock(Community.class);
        when(owner.getId()).thenReturn(2L);
        MarketCoupon c = coupon(MarketCoupon.DiscountType.FIXED, "10");
        c.setCommunity(owner);
        given(c);

        assertThatThrownBy(() -> couponService.redeemForOrder("save", BigDecimal.TEN, 1L))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(coupons, never()).incrementTimesUsed(any());
    }

    @Test
    @DisplayName("losing the race for the last use fails the redemption")
    void lastUseRace() {
        given(coupon(MarketCoupon.DiscountType.FIXED, "10"));
        when(coupons.incrementTimesUsed(1L)).thenReturn(0);
        assertThatThrownBy(() -> couponService.redeemForOrder("save", BigDecimal.TEN, 1L))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("a successful redemption counts exactly one use")
    void redemptionCountsOneUse() {
        given(coupon(MarketCoupon.DiscountType.FIXED, "10"));
        when(coupons.incrementTimesUsed(1L)).thenReturn(1);
        couponService.redeemForOrder("save", new BigDecimal("100"), 1L);
        verify(coupons).incrementTimesUsed(1L);
    }

    // ── Placing an order with a coupon ───────────────────────────────────────────────────

    private final MarketOrderRepository orders = mock(MarketOrderRepository.class);
    private final MarketInventoryEngine inventory = mock(MarketInventoryEngine.class);
    private final MarketCouponService mockedCoupons = mock(MarketCouponService.class);
    private final MarketOrderItemRepository itemRepo = mock(MarketOrderItemRepository.class);
    private final MarketListingRepository listings = mock(MarketListingRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final MarketOrderService orderService = new MarketOrderService(
            orders, itemRepo, listings, users,
            mock(MarketHandoverSecurityService.class), inventory, mock(MarketplaceSettlementService.class),
            mockedCoupons);

    private static Community community(long id) {
        Community c = mock(Community.class);
        when(c.getId()).thenReturn(id);
        return c;
    }

    private static AppUser user(long id) {
        AppUser u = mock(AppUser.class);
        when(u.getId()).thenReturn(id);
        when(u.getFullName()).thenReturn("User " + id);
        return u;
    }

    /** A 2 x 2500.00 listing order from seller 20 to buyer 10; the client's own figures are junk. */
    private MarketOrderResponse place(String code, String deliveryFee) {
        Community c1 = community(1L);
        AppUser buyer = user(10L);
        AppUser seller = user(20L);
        MarketListing listing = MarketListing.builder().id(100L).title("Bicycle").category("SPORT")
                .price(new BigDecimal("2500.00")).seller(seller).community(c1).availableQuantity(3).build();
        when(users.findById(20L)).thenReturn(Optional.of(seller));
        when(listings.findById(100L)).thenReturn(Optional.of(listing));
        when(orders.save(any())).thenAnswer(inv -> {
            MarketOrder o = inv.getArgument(0);
            if (o.getId() == null) o.setId(500L);
            return o;
        });
        when(itemRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        MarketOrderRequest req = MarketOrderRequest.builder().sellerId(20L).totalAmount(new BigDecimal("1.00"))
                .couponCode(code).deliveryFee(new BigDecimal(deliveryFee))
                .paymentMethod(MarketOrder.PaymentMethod.UPI)
                .items(List.of(MarketOrderRequest.OrderItemRequest.builder()
                        .listingId(100L).quantity(2).unitPrice(new BigDecimal("1.00")).build()))
                .build();
        return orderService.createOrder(req, buyer, c1);
    }

    private static MarketCouponDto.Response redeemed(MarketCoupon.DiscountType type, String discount) {
        return MarketCouponDto.Response.builder().code("SAVE50").discountType(type)
                .calculatedDiscount(new BigDecimal(discount)).build();
    }

    @Test
    @DisplayName("the order takes the coupon's worth from the server, not a flat amount")
    void orderUsesServerDiscount() {
        when(mockedCoupons.redeemForOrder(anyString(), any(), any())).thenReturn(redeemed(MarketCoupon.DiscountType.PERCENTAGE, "125.00"));

        MarketOrderResponse resp = place("save50", "30");

        verify(mockedCoupons).redeemForOrder(eq("save50"), eq(new BigDecimal("5000.00")), eq(1L));
        assertThat(resp.getDiscountAmount()).isEqualByComparingTo("125.00");
        assertThat(resp.getCouponCode()).isEqualTo("SAVE50");
        assertThat(resp.getTotalAmount()).isEqualByComparingTo("4905.00"); // 5000 - 125 + 30
    }

    @Test
    @DisplayName("a free-delivery coupon takes off the delivery fee")
    void freeDeliveryCoupon() {
        when(mockedCoupons.redeemForOrder(anyString(), any(), any())).thenReturn(redeemed(MarketCoupon.DiscountType.FREE_DELIVERY, "0"));

        MarketOrderResponse resp = place("save50", "30");

        assertThat(resp.getDiscountAmount()).isEqualByComparingTo("30");
        assertThat(resp.getTotalAmount()).isEqualByComparingTo("5000.00");
    }

    @Test
    @DisplayName("an unusable coupon fails the order instead of being quietly ignored")
    void invalidCouponFailsOrder() {
        when(mockedCoupons.redeemForOrder(anyString(), any(), any()))
                .thenThrow(new InvalidInputException("Coupon is expired or not yet active"));

        assertThatThrownBy(() -> place("old", "0")).isInstanceOf(InvalidInputException.class);
        verify(inventory, never()).commitReservation(anyString());
    }

    @Test
    @DisplayName("an order without a code gets no discount and never touches coupons")
    void noCouponNoDiscount() {
        MarketOrderResponse resp = place(null, "0");

        verify(mockedCoupons, never()).redeemForOrder(any(), any(), any());
        assertThat(resp.getDiscountAmount()).isEqualByComparingTo("0");
        assertThat(resp.getTotalAmount()).isEqualByComparingTo("5000.00");
    }

    // ── Paying for a listing order ───────────────────────────────────────────────────────

    private final MarketOrderRepository marketOrders = mock(MarketOrderRepository.class);
    private final CommerceOrderRepository commerceOrders = mock(CommerceOrderRepository.class);
    private final PayablePricing pricing = new PayablePricing(mock(EventBookingRegistrationRepository.class),
            mock(ResourceBookingRepository.class), mock(HealthAppointmentRepository.class),
            mock(HealthDoctorRepository.class), mock(FoodOrderRepository.class), mock(FoodGroceryOrderRepository.class),
            commerceOrders, mock(TripBookingRepository.class), mock(TripRepository.class),
            mock(PaymentOrderRepository.class));

    private MarketOrder listingOrder(MarketOrder.PaymentMethod method) {
        return MarketOrder.builder().id(7L).buyer(user(10L)).community(community(1L))
                .totalAmount(new BigDecimal("4905.00")).paymentMethod(method)
                .status(MarketOrder.OrderStatus.PENDING).paymentStatus(MarketOrder.PaymentStatus.PENDING).build();
    }

    private void withMarketOrders(MarketOrder order) {
        ReflectionTestUtils.setField(pricing, "marketOrders", marketOrders);
        when(marketOrders.findById(7L)).thenReturn(Optional.ofNullable(order));
    }

    @Test
    @DisplayName("the buyer owes the order's server-side total, read from the marketplace order")
    void buyerOwesTotal() {
        withMarketOrders(listingOrder(MarketOrder.PaymentMethod.UPI));
        assertThat(pricing.supports(PaymentReferenceType.MARKET_LISTING_ORDER)).isTrue();
        assertThat(pricing.priceForPayer(PaymentReferenceType.MARKET_LISTING_ORDER, 7L, 1L, 10L))
                .isEqualByComparingTo("4905.00");
        verify(commerceOrders, never()).findById(any());
    }

    @Test
    @DisplayName("nobody but the buyer, and nobody from another community, can pay for the order")
    void onlyTheBuyerCanPay() {
        withMarketOrders(listingOrder(MarketOrder.PaymentMethod.UPI));
        assertThatThrownBy(() -> pricing.priceForPayer(PaymentReferenceType.MARKET_LISTING_ORDER, 7L, 1L, 11L))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> pricing.priceForPayer(PaymentReferenceType.MARKET_LISTING_ORDER, 7L, 2L, 10L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("a cash-on-handover, cancelled or already paid order has nothing due online")
    void nothingDueOnline() {
        withMarketOrders(listingOrder(MarketOrder.PaymentMethod.CASH_ON_HANDOVER));
        assertThatThrownBy(() -> pricing.priceForPayer(PaymentReferenceType.MARKET_LISTING_ORDER, 7L, 1L, 10L))
                .isInstanceOf(ResponseStatusException.class);

        MarketOrder cancelled = listingOrder(MarketOrder.PaymentMethod.UPI);
        cancelled.setStatus(MarketOrder.OrderStatus.CANCELLED);
        withMarketOrders(cancelled);
        assertThatThrownBy(() -> pricing.priceForPayer(PaymentReferenceType.MARKET_LISTING_ORDER, 7L, 1L, 10L))
                .isInstanceOf(ResponseStatusException.class);

        MarketOrder paid = listingOrder(MarketOrder.PaymentMethod.UPI);
        paid.setPaymentStatus(MarketOrder.PaymentStatus.PAID);
        withMarketOrders(paid);
        assertThatThrownBy(() -> pricing.priceForPayer(PaymentReferenceType.MARKET_LISTING_ORDER, 7L, 1L, 10L))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @DisplayName("MARKETPLACE_ORDER still means a commerce order")
    void commerceTypeUnchanged() {
        ReflectionTestUtils.setField(pricing, "marketOrders", marketOrders);
        when(commerceOrders.findById(7L)).thenReturn(Optional.empty());
        assertThat(pricing.find(PaymentReferenceType.MARKETPLACE_ORDER, 7L, 1L, 10L)).isEmpty();
        verify(marketOrders, never()).findById(any());
    }

    // ── Confirming the payment ───────────────────────────────────────────────────────────

    private final MarketOrderRepository listenerOrders = mock(MarketOrderRepository.class);
    private final PaymentOrderRepository ledger = mock(PaymentOrderRepository.class);
    private final PayablePricing mockedPricing = mock(PayablePricing.class);
    private final ModulePaymentConfirmationListener listener = new ModulePaymentConfirmationListener(
            ledger, mock(EventBookingRegistrationRepository.class), mock(ResourceBookingRepository.class),
            mock(HealthAppointmentRepository.class), mock(FoodOrderRepository.class),
            mock(FoodGroceryOrderRepository.class), mock(CommerceOrderRepository.class),
            mock(CommerceInventoryService.class), mock(TripBookingRepository.class),
            mock(com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository.class),
            mock(com.manacommunity.api.sports.repository.SportsEventRegistrationRepository.class),
            mock(com.manacommunity.api.finance.service.InvoiceSettlementService.class), mockedPricing);

    private PaymentOrder paymentOrder() {
        PaymentOrder p = PaymentOrder.builder().id(99L).communityId(1L).gateway(PaymentGateway.RAZORPAY)
                .gatewayOrderId("gw-1").idempotencyKey("idem-1").referenceType(PaymentReferenceType.MARKET_LISTING_ORDER)
                .referenceId(7L).payerUserId(10L).amount(new BigDecimal("4905.00"))
                .status(PaymentOrderStatus.SUCCESS).build();
        when(ledger.findById(99L)).thenReturn(Optional.of(p));
        when(mockedPricing.supports(PaymentReferenceType.MARKET_LISTING_ORDER)).thenReturn(true);
        ReflectionTestUtils.setField(listener, "marketOrderRepo", listenerOrders);
        return p;
    }

    @Test
    @DisplayName("a captured payment marks the order PAID and confirms it for the seller")
    void captureMarksOrderPaid() {
        PaymentOrder p = paymentOrder();
        when(mockedPricing.covered(p)).thenReturn(true);
        MarketOrder order = listingOrder(MarketOrder.PaymentMethod.UPI);
        when(listenerOrders.findById(7L)).thenReturn(Optional.of(order));

        listener.onPaymentCaptured(new GatewayPaymentCapturedEvent(GatewayPaymentCapturedEvent.Gateway.RAZORPAY,
                "gw-1", "pay-1", new BigDecimal("4905.00"), "INR", "n", 99L));

        assertThat(order.getPaymentStatus()).isEqualTo(MarketOrder.PaymentStatus.PAID);
        assertThat(order.getStatus()).isEqualTo(MarketOrder.OrderStatus.CONFIRMED);
        verify(listenerOrders).save(order);
    }

    @Test
    @DisplayName("a payment that does not cover the price leaves the order unpaid")
    void partialPaymentLeavesOrderUnpaid() {
        PaymentOrder p = paymentOrder();
        when(mockedPricing.covered(p)).thenReturn(false);
        MarketOrder order = listingOrder(MarketOrder.PaymentMethod.UPI);
        when(listenerOrders.findById(7L)).thenReturn(Optional.of(order));

        listener.onPaymentCaptured(new GatewayPaymentCapturedEvent(GatewayPaymentCapturedEvent.Gateway.RAZORPAY,
                "gw-1", "pay-1", new BigDecimal("10.00"), "INR", "n", 99L));

        assertThat(order.getPaymentStatus()).isEqualTo(MarketOrder.PaymentStatus.PENDING);
        verify(listenerOrders, never()).save(any());
    }

    @Test
    @DisplayName("a failed attempt marks a pending order FAILED so it can be retried, but never undoes a paid one")
    void failureMarksPendingOrderOnly() {
        PaymentOrder p = paymentOrder();
        when(mockedPricing.covered(p)).thenReturn(false);
        MarketOrder pending = listingOrder(MarketOrder.PaymentMethod.UPI);
        when(listenerOrders.findById(7L)).thenReturn(Optional.of(pending));
        GatewayPaymentFailedEvent failed = new GatewayPaymentFailedEvent(
                99L, PaymentReferenceType.MARKET_LISTING_ORDER, 7L, 1L, "declined");

        listener.onPaymentFailed(failed);
        assertThat(pending.getPaymentStatus()).isEqualTo(MarketOrder.PaymentStatus.FAILED);
        assertThat(pending.getStatus()).isEqualTo(MarketOrder.OrderStatus.PENDING);

        MarketOrder paid = listingOrder(MarketOrder.PaymentMethod.UPI);
        paid.setPaymentStatus(MarketOrder.PaymentStatus.PAID);
        when(listenerOrders.findById(7L)).thenReturn(Optional.of(paid));
        listener.onPaymentFailed(failed);
        assertThat(paid.getPaymentStatus()).isEqualTo(MarketOrder.PaymentStatus.PAID);
    }
}
