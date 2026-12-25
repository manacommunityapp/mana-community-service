package com.manacommunity.api.slice.repository;

import com.manacommunity.api.parking.entity.ParkingBooking;
import com.manacommunity.api.parking.repository.ParkingBookingRepository;
import com.manacommunity.api.support.BaseRepositoryTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A reported visitor is still here until they leave, and is no longer listed once they have. */
class ParkingBookingRepositoryTest extends BaseRepositoryTest {

    /** Used by no other test: they share one database. */
    private static final long HERE = 990_701L;

    @Autowired ParkingBookingRepository bookings;

    @Test
    void aReportedVisitorCanStillBeFoundAndLeavesTheListOnCheckOut() {
        ParkingBooking earlier = booking("VIOLATION", true);
        ParkingBooking current = booking("ACTIVE", null);
        assertThat(bookings.findActiveByVehicle(HERE, "X")).contains(current);
        assertThat(bookings.findActiveByVehicle(HERE + 1, "X")).isEmpty();

        current.setStatus("VIOLATION");
        current.setWrongParkDetected(true);
        bookings.saveAndFlush(current);
        assertThat(bookings.findActiveByVehicle(HERE, "X")).contains(current);
        assertThat(bookings.findByCommunityIdAndWrongParkDetectedTrueAndCheckOutTimeIsNull(HERE)).hasSize(2);

        List.of(earlier, current).forEach(booking -> {
            booking.setStatus("COMPLETED");
            booking.setCheckOutTime(Instant.now());
            bookings.saveAndFlush(booking);
        });
        assertThat(bookings.findActiveByVehicle(HERE, "X")).isEmpty();
        assertThat(bookings.findByCommunityIdAndWrongParkDetectedTrueAndCheckOutTimeIsNull(HERE)).isEmpty();
    }

    private ParkingBooking booking(String status, Boolean wrong) {
        ParkingBooking booking = new ParkingBooking();
        booking.setCommunityId(HERE);
        booking.setBayId(1L);
        booking.setVehicleNumber("X");
        booking.setVehicleType("SEDAN");
        booking.setHostFlat("A-1");
        booking.setBookingType("VISITOR");
        booking.setStatus(status);
        booking.setCheckInTime(Instant.now());
        booking.setWrongParkDetected(wrong);
        return bookings.saveAndFlush(booking);
    }
}
