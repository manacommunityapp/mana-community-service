package com.manacommunity.api.health.service;

import java.math.BigDecimal;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.manacommunity.api.booking.entity.enums.PaymentStatus;
import com.manacommunity.api.health.entity.HealthAppointment;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Pays back the consultation fee of a paid appointment that will not happen.
 *
 * <p>Starts the refund on the appointment's payment order (it becomes
 * REFUND_PENDING, as room and facility bookings do) and marks the appointment
 * REFUND_PENDING. Call it inside the transaction that cancels the appointment,
 * before saving, so a refund that cannot start also stops the cancellation:
 * a paid appointment is never cancelled without its refund.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class HealthAppointmentRefund {

    private final ObjectProvider<UnifiedPaymentOrderService> payments;

    /** @return true when a refund was started */
    public boolean startIfPaid(HealthAppointment appointment) {
        if (appointment.getPaymentStatus() != PaymentStatus.PAID || appointment.getPaymentOrderId() == null) {
            return false;
        }
        BigDecimal fee = appointment.getConsultationFee();
        if (fee == null || fee.signum() <= 0) {
            return false;
        }
        UnifiedPaymentOrderService service = payments.getIfAvailable();
        if (service == null) {
            throw new IllegalStateException("Refunds are not available right now, so this paid appointment cannot be cancelled yet.");
        }
        service.initiateRefund(appointment.getPaymentOrderId(), fee);
        appointment.setPaymentStatus(PaymentStatus.REFUND_PENDING);
        log.info("[HealthRefund] Refund of {} started for appointment {} (payment order {})",
                fee, appointment.getId(), appointment.getPaymentOrderId());
        return true;
    }
}
