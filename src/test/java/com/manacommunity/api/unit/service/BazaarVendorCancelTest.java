package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.market.bazaar.entity.CommunityMarketEvent;
import com.manacommunity.api.market.bazaar.entity.MarketApplication;
import com.manacommunity.api.market.bazaar.entity.MarketBooking;
import com.manacommunity.api.market.bazaar.entity.MarketStall;
import com.manacommunity.api.market.bazaar.repository.*;
import com.manacommunity.api.market.bazaar.service.MarketBazaarService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.repository.CashfreeOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Bazaar vendors cancel their own stall")
class BazaarVendorCancelTest {

    private final MarketApplicationRepository applications = mock(MarketApplicationRepository.class);
    private final MarketBookingRepository bookings = mock(MarketBookingRepository.class);
    private final CashfreeOrderRepository cashfreeOrders = mock(CashfreeOrderRepository.class);
    private final CashfreePaymentService payments = mock(CashfreePaymentService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<CashfreePaymentService> paymentProvider = mock(ObjectProvider.class);
    private MarketBazaarService service;

    private final Community society = Community.builder().id(1L).build();
    private final AppUser vendor = AppUser.builder().id(10L).fullName("Vendor").community(society).build();
    private MarketApplication application;
    private MarketStall stall;
    private MarketBooking booking;
    private EventCommunity event;

    @BeforeEach
    void setUp() {
        when(paymentProvider.getIfAvailable()).thenReturn(payments);
        service = new MarketBazaarService(mock(MarketEventRepository.class), mock(EventCommunityRepository.class),
                mock(MarketStallRepository.class), applications, bookings, cashfreeOrders,
                paymentProvider, new ObjectMapper(), mock(AuditService.class));
        event = EventCommunity.builder().id(5L).title("Diwali Bazaar").community(society)
                .startDate(LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(5)).build();
        CommunityMarketEvent market = CommunityMarketEvent.builder().id(7L).event(event).build();
        stall = MarketStall.builder().id(3L).event(market).stallNumber("A-3").packageName("Basic").price(new BigDecimal("1500")).status("BOOKED").build();
        application = MarketApplication.builder().id(20L).event(market).stall(stall).applicant(vendor).vendorName("V")
                .businessName("B").category("Food").phone("9").products("Sweets").status("CONFIRMED").build();
        booking = MarketBooking.builder().id(30L).application(application).stall(stall).applicant(vendor)
                .amount(new BigDecimal("1500")).currency("INR").status("CONFIRMED").paymentOrderId("MANA-ORD-1").build();
        when(applications.findScoped(20L, 1L)).thenReturn(Optional.of(application));
        when(applications.save(any())).thenAnswer(i -> i.getArgument(0));
        when(bookings.findByApplicationId(20L)).thenReturn(Optional.of(booking));
    }

    @Test
    @DisplayName("A paid stall is refunded in full and freed")
    void paidStall() {
        var res = service.cancelOwn(vendor, 20L, "Not coming");
        verify(payments).initiateRefund(eq("MANA-ORD-1"), eq(new BigDecimal("1500")), anyString());
        assertThat(res.status()).isEqualTo("CANCELLED");
        assertThat(booking.getStatus()).isEqualTo("REFUND_PENDING");
        assertThat(stall.getStatus()).isEqualTo("AVAILABLE");
    }

    @Test
    @DisplayName("If the refund cannot start, nothing is cancelled")
    void refundFails() {
        when(payments.initiateRefund(any(), any(), any())).thenThrow(new RuntimeException("gateway down"));
        assertThatThrownBy(() -> service.cancelOwn(vendor, 20L, null)).isInstanceOf(RuntimeException.class);
        assertThat(application.getStatus()).isEqualTo("CONFIRMED");
        assertThat(stall.getStatus()).isEqualTo("BOOKED");
    }

    @Test
    @DisplayName("Within 24 hours of the event, paid stalls go through the organiser")
    void tooLate() {
        event.setStartDate(LocalDate.now(ZoneId.of("Asia/Kolkata")));
        assertThatThrownBy(() -> service.cancelOwn(vendor, 20L, null)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(payments);
    }

    @Test
    @DisplayName("Unpaid holds and pending applications are simply withdrawn")
    void unpaid() {
        application.setStatus("PAYMENT_PENDING");
        booking.setStatus("PAYMENT_PENDING");
        stall.setStatus("HELD");
        service.cancelOwn(vendor, 20L, null);
        assertThat(booking.getStatus()).isEqualTo("CANCELLED");
        assertThat(stall.getStatus()).isEqualTo("AVAILABLE");
        verifyNoInteractions(payments);

        application.setStatus("SUBMITTED");
        assertThat(service.cancelOwn(vendor, 20L, null).status()).isEqualTo("WITHDRAWN");
    }

    @Test
    @DisplayName("Only the vendor who applied can cancel")
    void otherVendor() {
        AppUser other = AppUser.builder().id(11L).community(society).build();
        assertThatThrownBy(() -> service.cancelOwn(other, 20L, null)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("Late payments are refunded once, only while the Cashfree order is still paid")
    void lateRefunds() {
        booking.setStatus("REFUND_PENDING");
        MarketBooking unpaid = MarketBooking.builder().id(31L).status("REFUND_PENDING").paymentOrderId("MANA-ORD-2").build();
        when(bookings.findTop50ByStatusAndRefundDueAtIsNotNullOrderByUpdatedAtAsc("REFUND_PENDING")).thenReturn(java.util.List.of(booking, unpaid));
        com.manacommunity.api.payments.entity.CashfreeOrder paid = new com.manacommunity.api.payments.entity.CashfreeOrder();
        paid.setManaOrderId("MANA-ORD-1"); paid.setStatus("PAID"); paid.setAmount(new BigDecimal("1500"));
        com.manacommunity.api.payments.entity.CashfreeOrder refunding = new com.manacommunity.api.payments.entity.CashfreeOrder();
        refunding.setManaOrderId("MANA-ORD-2"); refunding.setStatus("REFUND_PENDING"); refunding.setAmount(BigDecimal.TEN);
        when(cashfreeOrders.findByManaOrderId("MANA-ORD-1")).thenReturn(Optional.of(paid));
        when(cashfreeOrders.findByManaOrderId("MANA-ORD-2")).thenReturn(Optional.of(refunding));

        assertThat(service.refundLatePayments()).isEqualTo(1);
        verify(payments).initiateRefund(eq("MANA-ORD-1"), eq(new BigDecimal("1500")), anyString());
        verify(payments, never()).initiateRefund(eq("MANA-ORD-2"), any(), any());
        verify(bookings).clearRefundDue(30L);
        verify(bookings, never()).clearRefundDue(31L);
    }

    @Test
    @DisplayName("A repeated payment notice never makes a refund automatic")
    void repeatedNoticeIsNotRefunded() {
        when(bookings.findById(30L)).thenReturn(Optional.of(booking));
        for (String status : java.util.List.of("REFUND_PENDING", "CONFIRMED")) {
            booking.setStatus(status);
            service.confirmPaidBooking(30L, 10L, booking.getAmount());
            assertThat(booking.getStatus()).isEqualTo("REFUND_PENDING");
            assertThat(booking.getRefundDueAt()).as(status).isNull();
        }
    }

    @Test
    @DisplayName("A payment after the hold expired is marked due for an automatic refund; one in time is not")
    void latePaymentIsMarkedDue() {
        when(bookings.findById(30L)).thenReturn(Optional.of(booking));
        booking.setStatus("PAYMENT_PENDING");
        booking.setHoldExpiresAt(java.time.LocalDateTime.now().minusMinutes(1));
        service.confirmPaidBooking(30L, 10L, new BigDecimal("1500"));
        assertThat(booking.getStatus()).isEqualTo("REFUND_PENDING");
        assertThat(booking.getRefundDueAt()).isNotNull();

        booking.setRefundDueAt(null);
        booking.setStatus("PAYMENT_PENDING");
        booking.setHoldExpiresAt(java.time.LocalDateTime.now().plusMinutes(5));
        service.confirmPaidBooking(30L, 10L, new BigDecimal("1500"));
        assertThat(booking.getStatus()).isEqualTo("CONFIRMED");
        assertThat(booking.getRefundDueAt()).isNull();
    }
}
