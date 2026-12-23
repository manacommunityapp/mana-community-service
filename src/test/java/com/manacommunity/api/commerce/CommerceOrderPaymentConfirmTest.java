package com.manacommunity.api.commerce;

import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.service.CommerceInventoryService;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.food.repository.FoodGroceryOrderRepository;
import com.manacommunity.api.food.repository.FoodOrderRepository;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.health.repository.HealthDoctorRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.PayablePricing;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import com.manacommunity.api.transactioncore.listener.ModulePaymentConfirmationListener;
import com.manacommunity.api.trip.repository.TripBookingRepository;
import com.manacommunity.api.trip.repository.TripRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A Mana Fresh card/UPI order or an interiors materials order is paid through the shared
 * payments API (MARKETPLACE_ORDER). Paying must confirm it, as the commerce verify path does,
 * or the seller never sees it.
 */
class CommerceOrderPaymentConfirmTest {

    @Test
    void aPaidPendingCommerceOrderIsConfirmed() {
        PaymentOrderRepository orderRepo = mock(PaymentOrderRepository.class);
        CommerceOrderRepository commerceOrders = mock(CommerceOrderRepository.class);
        PayablePricing pricing = new PayablePricing(
                mock(EventBookingRegistrationRepository.class), mock(ResourceBookingRepository.class),
                mock(HealthAppointmentRepository.class), mock(HealthDoctorRepository.class),
                mock(FoodOrderRepository.class), mock(FoodGroceryOrderRepository.class),
                commerceOrders, mock(TripBookingRepository.class), mock(TripRepository.class), orderRepo);
        ModulePaymentConfirmationListener listener = new ModulePaymentConfirmationListener(
                orderRepo, mock(EventBookingRegistrationRepository.class), mock(ResourceBookingRepository.class),
                mock(HealthAppointmentRepository.class), mock(FoodOrderRepository.class),
                mock(FoodGroceryOrderRepository.class), commerceOrders, mock(CommerceInventoryService.class),
                mock(TripBookingRepository.class), mock(HomeServiceBookingRepository.class),
                mock(SportsEventRegistrationRepository.class), mock(InvoiceSettlementService.class), pricing);

        CommerceOrder freshOrder = CommerceOrder.builder()
                .id(55L).orderNumber("MF-55")
                .buyer(AppUser.builder().id(101L).build())
                .community(Community.builder().id(7L).build())
                .totalAmount(new BigDecimal("420.00"))
                .status(CommerceOrderStatus.PENDING).paymentStatus("PENDING")
                .build();
        PaymentOrder payment = PaymentOrder.builder()
                .id(77L).communityId(7L).payerUserId(101L).gateway(PaymentGateway.CASHFREE)
                .gatewayOrderId("CF-77").gatewayPaymentId("CF-PAY-77")
                .referenceType(PaymentReferenceType.MARKETPLACE_ORDER).referenceId(55L)
                .amount(new BigDecimal("420.00")).status(PaymentOrderStatus.SUCCESS).build();
        when(commerceOrders.findById(55L)).thenReturn(Optional.of(freshOrder));
        when(orderRepo.findById(77L)).thenReturn(Optional.of(payment));
        when(orderRepo.findByReferenceTypeAndReferenceId(PaymentReferenceType.MARKETPLACE_ORDER, 55L))
                .thenReturn(List.of(payment));

        listener.onPaymentCaptured(new GatewayPaymentCapturedEvent(
                GatewayPaymentCapturedEvent.Gateway.CASHFREE, "CF-77", "CF-PAY-77",
                new BigDecimal("420.00"), "INR", "Mana Fresh order MF-55", 77L));

        assertThat(freshOrder.getPaymentStatus()).isEqualTo("PAID");
        assertThat(freshOrder.getStatus()).isEqualTo(CommerceOrderStatus.CONFIRMED);
    }
}
