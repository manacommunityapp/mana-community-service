package com.manacommunity.api.unit.service;

import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.entity.enums.PaymentStatus;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.health.entity.HealthAppointment;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.payments.service.RefundStatusSync;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService.PaymentOrderRefundedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Refunds: the appointment or booking shows the money as returned")
class RefundStatusSyncTest {

    private final HealthAppointmentRepository appointments = mock(HealthAppointmentRepository.class);
    private final ResourceBookingRepository bookings = mock(ResourceBookingRepository.class);
    private final RefundStatusSync sync = new RefundStatusSync(appointments, bookings);

    @Test
    @DisplayName("A pending refund becomes refunded, or partly refunded")
    void marksRefunded() {
        HealthAppointment appt = new HealthAppointment();
        appt.setPaymentStatus(PaymentStatus.REFUND_PENDING);
        ResourceBooking booking = new ResourceBooking();
        booking.setPaymentStatus(PaymentStatus.REFUND_PENDING);
        when(appointments.findByPaymentOrderId(4L)).thenReturn(List.of(appt));
        when(bookings.findByPaymentOrderId(5L)).thenReturn(List.of(booking));

        sync.onRefunded(new PaymentOrderRefundedEvent(4L, true));
        sync.onRefunded(new PaymentOrderRefundedEvent(5L, false));

        assertThat(appt.getPaymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(booking.getPaymentStatus()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);
    }

    @Test
    @DisplayName("Records that were not waiting for a refund are left alone")
    void leavesOthers() {
        HealthAppointment paid = new HealthAppointment();
        paid.setPaymentStatus(PaymentStatus.PAID);
        when(appointments.findByPaymentOrderId(4L)).thenReturn(List.of(paid));
        when(bookings.findByPaymentOrderId(4L)).thenReturn(List.of());

        sync.onRefunded(new PaymentOrderRefundedEvent(4L, true));

        assertThat(paid.getPaymentStatus()).isEqualTo(PaymentStatus.PAID);
        verify(appointments, never()).save(any());
    }
}
