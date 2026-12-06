package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.booking.entity.enums.PaymentStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class AmenityGateTest {

    private final LocalDate day = LocalDate.of(2026, 12, 7);

    private ResourceBooking booking(BookingStatus status, PaymentStatus payment) {
        return ResourceBooking.builder().bookingDate(day).startTime(LocalTime.of(18, 0)).endTime(LocalTime.of(19, 0))
                .status(status).paymentStatus(payment).build();
    }

    private LocalDateTime at(int hour, int minute) {
        return LocalDateTime.of(2026, 12, 7, hour, minute);
    }

    @Test
    void aPaidBookingMayEnterFromHalfAnHourBeforeUntilItEnds() {
        ResourceBooking paid = booking(BookingStatus.CONFIRMED, PaymentStatus.PAID);
        assertThat(ResourceBookingService.gateHold(paid, at(17, 29))).contains("Too early");
        assertThat(ResourceBookingService.gateHold(paid, at(17, 30))).isNull();
        assertThat(ResourceBookingService.gateHold(paid, at(18, 45))).isNull();
        assertThat(ResourceBookingService.gateHold(paid, at(19, 1))).contains("ended");
    }

    @Test
    void anotherDayIsRefused() {
        ResourceBooking tomorrow = booking(BookingStatus.CONFIRMED, PaymentStatus.PAID);
        tomorrow.setBookingDate(day.plusDays(1));
        assertThat(ResourceBookingService.gateHold(tomorrow, at(18, 0))).contains("Booked for");
    }

    @Test
    void anUnpaidBookingWaitsUnlessItIsFreeOrPayLater() {
        assertThat(ResourceBookingService.gateHold(booking(BookingStatus.CONFIRMED, PaymentStatus.PENDING), at(18, 0)))
                .contains("Payment");
        assertThat(ResourceBookingService.gateHold(booking(BookingStatus.CONFIRMED, PaymentStatus.WAIVED), at(18, 0))).isNull();
        ResourceBooking later = booking(BookingStatus.CONFIRMED, PaymentStatus.PENDING);
        later.setPayLater(true);
        assertThat(ResourceBookingService.gateHold(later, at(18, 0))).isNull();
    }

    @Test
    void onlyConfirmedBookingsGetIn() {
        assertThat(ResourceBookingService.gateHold(booking(BookingStatus.CANCELLED, PaymentStatus.PAID), at(18, 0))).contains("cancelled");
        assertThat(ResourceBookingService.gateHold(booking(BookingStatus.PENDING, PaymentStatus.PAID), at(18, 0))).contains("pending");
        assertThat(ResourceBookingService.gateHold(booking(BookingStatus.CHECKED_IN, PaymentStatus.PAID), at(18, 0))).isEqualTo("Already inside");
    }
}
