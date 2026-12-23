package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.homeservices.model.DomesticStaff;
import com.manacommunity.api.homeservices.model.StaffAttendance;
import com.manacommunity.api.homeservices.repository.DomesticStaffRepository;
import com.manacommunity.api.homeservices.repository.StaffAttendanceRepository;
import com.manacommunity.api.homeservices.service.StaffMonthlyAttendanceService;
import com.manacommunity.api.model.Community;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Monthly domestic-help attendance")
class StaffAndParcelEndpointsTest {

    @Test
    void monthOfAttendance() {
        DomesticStaffRepository staff = mock(DomesticStaffRepository.class);
        StaffAttendanceRepository attendance = mock(StaffAttendanceRepository.class);
        StaffMonthlyAttendanceService service = new StaffMonthlyAttendanceService(staff, attendance);
        DomesticStaff maid = new DomesticStaff();
        maid.setId(4L);
        maid.setName("Lakshmi");
        maid.setCommunity(Community.builder().id(1L).build());
        when(staff.findById(4L)).thenReturn(Optional.of(maid));

        LocalDate last = LocalDate.now(ZoneId.of("Asia/Kolkata")).minusMonths(1);
        StaffAttendance day2 = new StaffAttendance();
        day2.setDate(last.withDayOfMonth(2));
        day2.setStatus(StaffAttendance.AttendanceStatus.CHECKED_OUT);
        day2.setCheckInTime(LocalTime.of(8, 5));
        StaffAttendance day3 = new StaffAttendance();
        day3.setDate(last.withDayOfMonth(3));
        day3.setStatus(StaffAttendance.AttendanceStatus.ON_LEAVE);
        when(attendance.findByStaffIdAndDateBetweenOrderByDateAsc(eq(4L), any(), any())).thenReturn(List.of(day2, day3));

        var m = service.month(1L, 4L, last.getYear(), last.getMonthValue());
        assertThat(m.days()).hasSize(last.lengthOfMonth());
        assertThat(m.days().get(1).status()).isEqualTo("CHECKED_OUT");
        assertThat(m.summary().present()).isEqualTo(1);
        assertThat(m.summary().onLeave()).isEqualTo(1);
        assertThat(m.summary().notMarked()).isEqualTo(last.lengthOfMonth() - 2);

        assertThatThrownBy(() -> service.month(2L, 4L, last.getYear(), last.getMonthValue())).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.month(1L, 4L, last.getYear(), 13)).isInstanceOf(IllegalArgumentException.class);
    }
}
