package com.manacommunity.api.unit.service;

import com.manacommunity.api.communityops.attendance.AttendanceStatus;
import com.manacommunity.api.communityops.attendance.StaffNames;
import com.manacommunity.api.communityops.attendance.StaffShift;
import com.manacommunity.api.communityops.attendance.StaffShiftView;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("StaffNames")
class StaffNamesTest {

    @Test
    void namesEachShiftAndKeepsAnUnknownStaffMemberVisible() {
        AppUserRepository users = mock(AppUserRepository.class);
        when(users.findAllById(any())).thenReturn(List.of(AppUser.builder().id(1L).fullName("Asha").role("STAFF").build()));

        List<StaffShiftView> views = new StaffNames(users).shifts(List.of(shift(1L), shift(2L)));

        assertThat(views).extracting(StaffShiftView::staffName).containsExactly("Asha", "Staff #2");
        assertThat(views.get(0).shift()).isEqualTo("09:00\u201318:00");
        assertThat(views.get(0).role()).isEqualTo("STAFF");
    }

    private static StaffShift shift(Long staffUserId) {
        return StaffShift.builder().staffUserId(staffUserId).shiftDate(LocalDate.of(2026, 1, 2))
                .expectedStart(LocalTime.of(9, 0)).expectedEnd(LocalTime.of(18, 0))
                .status(AttendanceStatus.PRESENT).build();
    }
}
