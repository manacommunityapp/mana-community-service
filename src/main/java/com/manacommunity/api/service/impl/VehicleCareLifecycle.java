package com.manacommunity.api.service.impl;

import com.manacommunity.api.model.VehicleCareBooking;
import com.manacommunity.api.model.VehicleCarePlan;
import com.manacommunity.api.model.VehicleServiceSlot;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.repository.VehicleCareBookingRepository;
import com.manacommunity.api.repository.VehicleCarePlanRepository;
import com.manacommunity.api.repository.VehicleServiceSlotRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * What happens to vehicle-care bookings and plans around payment: confirming them when the
 * money arrives, expiring ones left unpaid, and giving back the slot and plan wash a booking
 * held.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VehicleCareLifecycle {

    /** An unpaid booking keeps its slot this long. */
    static final long UNPAID_BOOKING_MINUTES = 30;
    /** An unpaid plan is dropped after this long. */
    static final long UNPAID_PLAN_HOURS = 24;

    private final VehicleCareBookingRepository bookingRepo;
    private final VehicleCarePlanRepository planRepo;
    private final VehicleServiceSlotRepository slotRepo;
    private final ObjectProvider<UnifiedPaymentOrderService> paymentOrders;
    private Clock clock = Clock.systemDefaultZone();

    void setClock(Clock clock) {
        this.clock = clock;
    }

    /** Frees the slot and returns the plan wash a booking was holding. */
    public void releaseHolds(VehicleCareBooking booking) {
        VehicleServiceSlot slot = booking.getSlot();
        if (slot != null && slot.getBookedCount() > 0) {
            slot.setBookedCount(slot.getBookedCount() - 1);
            slotRepo.save(slot);
        }
        VehicleCarePlan plan = booking.getPlan();
        if (plan != null && plan.getCreditsUsed() > 0) {
            plan.setCreditsUsed(plan.getCreditsUsed() - 1);
            planRepo.save(plan);
        }
    }

    /** Gives the money back for a booking that was paid through a payment order. */
    public boolean refund(VehicleCareBooking booking) {
        if (booking.getPaymentOrderId() == null || booking.getTotalAmount() == null
                || booking.getTotalAmount().signum() <= 0) {
            return false;
        }
        UnifiedPaymentOrderService service = paymentOrders.getIfAvailable();
        if (service == null) {
            log.warn("[VehicleCare] Booking {} needs a refund of {}, but payments are unavailable; refund it by hand",
                    booking.getBookingNumber(), booking.getTotalAmount());
            return false;
        }
        service.initiateRefund(Long.valueOf(booking.getPaymentOrderId()), booking.getTotalAmount());
        log.info("[VehicleCare] Refund of {} started for booking {}", booking.getTotalAmount(), booking.getBookingNumber());
        return true;
    }

    /**
     * The payment for a booking succeeded. An unpaid booking is confirmed. One that expired
     * while the resident was paying is confirmed again if its slot still has room; otherwise
     * the money goes back.
     */
    @Transactional
    public void bookingPaid(Long bookingId, Long paymentOrderId, String gatewayPaymentId) {
        VehicleCareBooking booking = bookingRepo.findById(bookingId).orElse(null);
        if (booking == null) return;
        booking.setPaymentOrderId(String.valueOf(paymentOrderId));
        booking.setPaymentReference(gatewayPaymentId);
        switch (booking.getStatus()) {
            case "PENDING_PAYMENT" -> booking.setStatus("CONFIRMED");
            case "PAYMENT_FAILED" -> {
                VehicleServiceSlot slot = slotRepo.findByIdForUpdate(booking.getSlot().getId()).orElse(null);
                boolean upcoming = slot != null && !slot.getSlotDate().isBefore(LocalDate.now(clock));
                if (upcoming && slot.getBookedCount() < slot.getTotalCapacity()) {
                    slot.setBookedCount(slot.getBookedCount() + 1);
                    slotRepo.save(slot);
                    booking.setStatus("CONFIRMED");
                    log.info("[VehicleCare] Booking {} paid after it lapsed; slot still free, confirmed", booking.getBookingNumber());
                } else {
                    booking.setStatus("CANCELLED");
                    bookingRepo.save(booking);
                    refund(booking);
                    log.info("[VehicleCare] Booking {} paid after its slot was given away; refunding", booking.getBookingNumber());
                    return;
                }
            }
            default -> log.info("[VehicleCare] Payment for booking {} arrived in status {}; left as is",
                    booking.getBookingNumber(), booking.getStatus());
        }
        bookingRepo.save(booking);
    }

    /** The payment for a plan succeeded: the month of washes starts today. */
    @Transactional
    public void planPaid(Long planId, String gatewayPaymentId) {
        VehicleCarePlan plan = planRepo.findById(planId).orElse(null);
        if (plan == null) return;
        if ("PENDING_PAYMENT".equals(plan.getStatus()) || "EXPIRED".equals(plan.getStatus())) {
            LocalDate today = LocalDate.now(clock);
            plan.setStatus("ACTIVE");
            plan.setCreditsUsed(0);
            plan.setStartDate(today);
            plan.setEndDate(today.plusMonths(1));
        }
        plan.setPaymentReference(gatewayPaymentId);
        planRepo.save(plan);
    }

    /** Bookings left unpaid give their slot and plan wash back; unpaid plans are dropped. */
    @Scheduled(fixedDelayString = "${app.vehicle-care.expiry-ms:300000}", initialDelayString = "${app.vehicle-care.expiry-initial-ms:60000}")
    @Transactional
    public void expireUnpaid() {
        LocalDateTime now = LocalDateTime.now(clock);
        for (VehicleCareBooking booking : bookingRepo.findByStatusAndCreatedAtBefore(
                "PENDING_PAYMENT", now.minusMinutes(UNPAID_BOOKING_MINUTES))) {
            booking.setStatus("PAYMENT_FAILED");
            releaseHolds(booking);
            bookingRepo.save(booking);
        }
        for (VehicleCarePlan plan : planRepo.findByStatusAndCreatedAtBefore(
                "PENDING_PAYMENT", now.minusHours(UNPAID_PLAN_HOURS))) {
            plan.setStatus("EXPIRED");
            planRepo.save(plan);
        }
    }

    static boolean isPaidAmount(BigDecimal amount) {
        return amount != null && amount.signum() > 0;
    }
}
