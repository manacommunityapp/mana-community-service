package com.manacommunity.api.slice.repository;

import com.manacommunity.api.homeservice.model.entity.HomeServiceBookingEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingStatus;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingType;
import com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository;
import com.manacommunity.api.support.BaseRepositoryTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Home service booking clashes")
class HomeServiceBookingConflictTest extends BaseRepositoryTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 21);

    @Autowired private HomeServiceBookingRepository repository;

    private void booked(LocalDate day, LocalDate lastDay, HomeServiceBookingType type, HomeServiceBookingStatus status) {
        repository.deleteAll();
        repository.saveAndFlush(HomeServiceBookingEntity.builder().id(UUID.randomUUID().toString()).communityId("1").residentUserId("10")
                .flatNumber("A-1").workerId("w1").categoryId("PLUMBING").bookingType(type).price(BigDecimal.TEN)
                .startDate(day).endDate(lastDay).startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(12, 0)).status(status).build());
    }

    private boolean clashes(LocalDate from, LocalDate to, int startHour) {
        return !repository.findConflictingBookings("w1", from, to, LocalTime.of(startHour, 0), LocalTime.of(startHour + 1, 0)).isEmpty();
    }

    @Test
    @DisplayName("A single visit blocks only its own day and time")
    void singleVisit() {
        booked(MONDAY, null, HomeServiceBookingType.ONE_TIME, HomeServiceBookingStatus.REQUESTED);
        assertThat(clashes(MONDAY, MONDAY, 10)).isTrue();
        assertThat(clashes(MONDAY, MONDAY, 12)).isFalse();
        assertThat(clashes(MONDAY.plusDays(1), MONDAY.plusDays(1), 10)).isFalse();
        assertThat(clashes(MONDAY.minusDays(3), LocalDate.of(9999, 12, 31), 10)).isTrue();
    }

    @Test
    @DisplayName("A monthly booking blocks later days until it ends")
    void monthly() {
        booked(MONDAY, null, HomeServiceBookingType.MONTHLY, HomeServiceBookingStatus.CONFIRMED);
        assertThat(clashes(MONDAY.plusDays(40), MONDAY.plusDays(40), 10)).isTrue();
        assertThat(clashes(MONDAY.minusDays(1), MONDAY.minusDays(1), 10)).isFalse();
        booked(MONDAY, MONDAY.plusDays(7), HomeServiceBookingType.MONTHLY, HomeServiceBookingStatus.CONFIRMED);
        assertThat(clashes(MONDAY.plusDays(40), MONDAY.plusDays(40), 10)).isFalse();
    }

    @Test
    @DisplayName("A cancelled booking blocks nothing")
    void cancelled() {
        booked(MONDAY, null, HomeServiceBookingType.ONE_TIME, HomeServiceBookingStatus.CANCELLED_BY_RESIDENT);
        assertThat(clashes(MONDAY, MONDAY, 10)).isFalse();
    }
}
