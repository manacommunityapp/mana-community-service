package com.manacommunity.api.communityops.attendance;

import java.time.LocalDate;

/** A leave request with the staff member's name. */
public record StaffLeaveView(
        Long id, Long staffUserId, Long staffId, String staffName, LeaveType leaveType,
        LocalDate fromDate, LocalDate toDate, String reason, LeaveStatus status
) {
    static StaffLeaveView of(StaffLeaveRequest r, String staffName) {
        return new StaffLeaveView(r.getId(), r.getStaffUserId(), r.getStaffUserId(), staffName,
                r.getLeaveType(), r.getFromDate(), r.getToDate(), r.getReason(), r.getStatus());
    }
}
