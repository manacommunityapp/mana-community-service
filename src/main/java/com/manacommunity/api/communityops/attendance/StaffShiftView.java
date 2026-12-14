package com.manacommunity.api.communityops.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * A shift with the staff member's name. It keeps every field of {@link StaffShift} and adds the
 * names the web page reads: {@code staffId}, {@code staffName}, {@code role}, {@code shift},
 * {@code date}, {@code clockIn} and {@code clockOut}.
 */
public record StaffShiftView(
        Long id, Long communityId, Long staffUserId, LocalDate shiftDate, LocalTime expectedStart,
        LocalTime expectedEnd, Instant actualStart, Instant actualEnd, AttendanceStatus status,
        Long markedBy, String notes,
        Long staffId, String staffName, String role, String shift, LocalDate date,
        Instant clockIn, Instant clockOut
) {
    static StaffShiftView of(StaffShift s, String staffName, String role) {
        return new StaffShiftView(
                s.getId(), s.getCommunityId(), s.getStaffUserId(), s.getShiftDate(), s.getExpectedStart(),
                s.getExpectedEnd(), s.getActualStart(), s.getActualEnd(), s.getStatus(),
                s.getMarkedBy(), s.getNotes(),
                s.getStaffUserId(), staffName, role, s.getExpectedStart() + "\u2013" + s.getExpectedEnd(),
                s.getShiftDate(), s.getActualStart(), s.getActualEnd());
    }
}
