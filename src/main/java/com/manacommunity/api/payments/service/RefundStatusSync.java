package com.manacommunity.api.payments.service;

import com.manacommunity.api.booking.entity.enums.PaymentStatus;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * When a refund's money is back with the payer, the health appointment or room booking it paid for
 * moves from "refund pending" to refunded (or partly refunded), so residents and the office see it.
 * Runs in the transaction that marks the payment order refunded.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundStatusSync {

    private final HealthAppointmentRepository appointments;
    private final ResourceBookingRepository bookings;

    @EventListener
    public void onRefunded(UnifiedPaymentOrderService.PaymentOrderRefundedEvent event) {
        PaymentStatus done = event.fullyRefunded() ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
        appointments.findByPaymentOrderId(event.orderId()).stream()
                .filter(a -> a.getPaymentStatus() == PaymentStatus.REFUND_PENDING)
                .forEach(a -> {
                    a.setPaymentStatus(done);
                    appointments.save(a);
                    log.info("[RefundSync] appointment {} payment {}", a.getId(), done);
                });
        bookings.findByPaymentOrderId(event.orderId()).stream()
                .filter(b -> b.getPaymentStatus() == PaymentStatus.REFUND_PENDING)
                .forEach(b -> {
                    b.setPaymentStatus(done);
                    bookings.save(b);
                    log.info("[RefundSync] booking {} payment {}", b.getId(), done);
                });
    }
}
