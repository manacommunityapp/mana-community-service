package com.manacommunity.api.integration;

import com.manacommunity.api.amenity.entity.Facility;
import com.manacommunity.api.amenity.entity.FacilitySlot;
import com.manacommunity.api.amenity.repository.FacilityRepository;
import com.manacommunity.api.amenity.repository.FacilitySlotRepository;
import com.manacommunity.api.amenity.repository.FacilitySlotReservationRepository;
import com.manacommunity.api.amenity.service.SlotBookingService;
import com.manacommunity.api.support.BaseIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full-stack PostgreSQL Testcontainers concurrency integration test.
 * Verifies 500 simultaneous booking attempts against real PostgreSQL row locking
 * ({@code SELECT ... FOR UPDATE} via {@code PESSIMISTIC_WRITE}).
 */
@DisplayName("Amenity Slot Booking — 500 Simultaneous PostgreSQL Integration Test")
class SlotBookingConcurrencyIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private SlotBookingService bookingService;

    @Autowired
    private FacilityRepository facilityRepository;

    @Autowired
    private FacilitySlotRepository slotRepository;

    @Autowired
    private FacilitySlotReservationRepository reservationRepository;

    @Test
    @DisplayName("PostgreSQL enforces zero double-bookings across 500 simultaneous requests")
    void postgres500SimultaneousBookingAttempts() throws Exception {
        Facility facility = facilityRepository.save(Facility.builder()
                .communityId(901L)
                .facilityCode("PG-CONC-" + System.nanoTime())
                .name("PostgreSQL Concurrency Court")
                .facilityType("BADMINTON")
                .capacity(1)
                .maxBookingsPerFlatPerWeek(5)
                .maxConcurrentPeakBookings(2)
                .active(true)
                .build());

        FacilitySlot slot = slotRepository.save(FacilitySlot.builder()
                .facilityId(facility.getId())
                .communityId(901L)
                .slotDate(LocalDate.now().plusDays(3))
                .startTime(LocalTime.of(17, 0))
                .endTime(LocalTime.of(18, 0))
                .status("AVAILABLE")
                .capacity(1)
                .bookedCount(0)
                .isPeakHour(false)
                .build());

        int attempts = 500;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(attempts);

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger rejections = new AtomicInteger();
        List<Throwable> errors = new CopyOnWriteArrayList<>();

        for (int i = 0; i < attempts; i++) {
            final long residentId = 50_000L + i;
            final String flatNo = "PG-" + (100 + i);
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    SlotBookingService.BookingResult res = bookingService.bookSlot(slot.getId(), residentId, flatNo);
                    if (res.success()) {
                        successes.incrementAndGet();
                    } else {
                        rejections.incrementAndGet();
                    }
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(90, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(errors).isEmpty();
        assertThat(successes.get()).isEqualTo(1);
        assertThat(rejections.get()).isEqualTo(499);
        assertThat(reservationRepository.countBySlotIdAndStatus(slot.getId(), "BOOKED")).isEqualTo(1L);
    }
}
