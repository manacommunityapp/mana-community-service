package com.manacommunity.api.slice.booking;

import com.manacommunity.api.amenity.entity.Facility;
import com.manacommunity.api.amenity.entity.FacilitySlot;
import com.manacommunity.api.amenity.repository.FacilityRepository;
import com.manacommunity.api.amenity.repository.FacilitySlotRepository;
import com.manacommunity.api.amenity.repository.FacilitySlotReservationRepository;
import com.manacommunity.api.amenity.service.SlotBookingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 500-thread simultaneous booking stress test exercising real JPA + DB
 * pessimistic row locks ({@code PESSIMISTIC_WRITE}) in PostgreSQL-mode H2.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = SlotBooking500ConcurrencyTest.ScopedJpaConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:booking500db;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=VALUE;LOCK_TIMEOUT=15000",
        "spring.datasource.hikari.maximum-pool-size=32"
})
@DisplayName("SlotBookingService — 500 Simultaneous Booking Attempts")
class SlotBooking500ConcurrencyTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = {
            "com.manacommunity.api.amenity.entity"
    })
    @EnableJpaRepositories(basePackages = {
            "com.manacommunity.api.amenity.repository"
    })
    @Import(SlotBookingService.class)
    static class ScopedJpaConfig {}

    @Autowired
    private SlotBookingService bookingService;

    @Autowired
    private FacilityRepository facilityRepository;

    @Autowired
    private FacilitySlotRepository slotRepository;

    @Autowired
    private FacilitySlotReservationRepository reservationRepository;

    @Test
    @DisplayName("500 concurrent booking attempts on single-capacity slot yield exactly 1 success and 499 clean rejections")
    void singleCapacity500SimultaneousAttempts() throws Exception {
        Facility facility = facilityRepository.save(Facility.builder()
                .communityId(701L)
                .facilityCode("COURT-CONC-1-" + System.nanoTime())
                .name("Concurrency Tennis Court")
                .facilityType("TENNIS")
                .capacity(1)
                .maxBookingsPerFlatPerWeek(5)
                .maxConcurrentPeakBookings(2)
                .active(true)
                .build());

        FacilitySlot slot = slotRepository.save(FacilitySlot.builder()
                .facilityId(facility.getId())
                .communityId(701L)
                .slotDate(LocalDate.now().plusDays(1))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 0))
                .status("AVAILABLE")
                .capacity(1)
                .bookedCount(0)
                .isPeakHour(false)
                .build());

        ConcurrencyOutcome outcome = runSimultaneousBookings(slot.getId(), 500, "S1");

        assertThat(outcome.unexpectedErrors()).isEmpty();
        assertThat(outcome.successCount()).isEqualTo(1);
        assertThat(outcome.rejectedCount()).isEqualTo(499);

        FacilitySlot reloaded = slotRepository.findById(slot.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("BOOKED");
        assertThat(reloaded.getBookedCount()).isEqualTo(1);
        assertThat(reservationRepository.countBySlotIdAndStatus(slot.getId(), "BOOKED")).isEqualTo(1L);
    }

    @Test
    @DisplayName("500 concurrent booking attempts on 10-capacity slot yield exactly 10 successes and 490 clean rejections")
    void multiCapacity500SimultaneousAttempts() throws Exception {
        Facility facility = facilityRepository.save(Facility.builder()
                .communityId(702L)
                .facilityCode("HALL-CONC-10-" + System.nanoTime())
                .name("Concurrency Badminton Hall")
                .facilityType("BADMINTON")
                .capacity(10)
                .maxBookingsPerFlatPerWeek(5)
                .maxConcurrentPeakBookings(2)
                .active(true)
                .build());

        FacilitySlot slot = slotRepository.save(FacilitySlot.builder()
                .facilityId(facility.getId())
                .communityId(702L)
                .slotDate(LocalDate.now().plusDays(2))
                .startTime(LocalTime.of(19, 0))
                .endTime(LocalTime.of(20, 0))
                .status("AVAILABLE")
                .capacity(10)
                .bookedCount(0)
                .isPeakHour(false)
                .build());

        ConcurrencyOutcome outcome = runSimultaneousBookings(slot.getId(), 500, "M10");

        assertThat(outcome.unexpectedErrors()).isEmpty();
        assertThat(outcome.successCount()).isEqualTo(10);
        assertThat(outcome.rejectedCount()).isEqualTo(490);

        FacilitySlot reloaded = slotRepository.findById(slot.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("BOOKED");
        assertThat(reloaded.getBookedCount()).isEqualTo(10);
        assertThat(reservationRepository.countBySlotIdAndStatus(slot.getId(), "BOOKED")).isEqualTo(10L);
    }

    private ConcurrencyOutcome runSimultaneousBookings(Long slotId, int totalAttempts, String flatPrefix) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(totalAttempts);
        CountDownLatch ready = new CountDownLatch(totalAttempts);
        CountDownLatch startGun = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(totalAttempts);

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger rejections = new AtomicInteger();
        List<Throwable> errors = new CopyOnWriteArrayList<>();

        for (int i = 0; i < totalAttempts; i++) {
            final long residentId = 10_000L + i;
            final String flatNo = flatPrefix + "-" + (100 + i);
            pool.submit(() -> {
                ready.countDown();
                try {
                    startGun.await();
                    SlotBookingService.BookingResult result = bookingService.bookSlot(slotId, residentId, flatNo);
                    if (result.success()) {
                        successes.incrementAndGet();
                    } else {
                        rejections.incrementAndGet();
                    }
                } catch (Throwable t) {
                    errors.add(t);
                } finally {
                    finished.countDown();
                }
            });
        }

        assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
        startGun.countDown();
        assertThat(finished.await(60, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        return new ConcurrencyOutcome(successes.get(), rejections.get(), new ArrayList<>(errors));
    }

    private record ConcurrencyOutcome(int successCount, int rejectedCount, List<Throwable> unexpectedErrors) {}
}
