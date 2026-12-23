package com.manacommunity.api.communityops.attendance;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/staff/attendance")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class StaffAttendanceController {

    private final StaffAttendanceService service;
    private final StaffNames names;

    @GetMapping("/today")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<List<StaffShiftView>> today(@AuthenticationPrincipal UserPrincipal principal) {
        // The same "today" that clock-in and marking record.
        LocalDate today = LocalDate.now();
        return ResponseEntity.ok(names.shifts(
                service.getReport(ErpTenantGuard.requireCommunityId(principal), today, today)));
    }

    /** Shown on the staff clock-in screen: whether I am clocked in now, since when, and minutes worked today. */
    public record MyShiftStatus(boolean clockedIn, java.time.Instant clockedInSince, long totalMinutesToday) {}

    @GetMapping("/status")
    public ResponseEntity<MyShiftStatus> myStatus(@AuthenticationPrincipal UserPrincipal principal) {
        Long me = ErpTenantGuard.requireUserId(principal);
        return ResponseEntity.ok(service.myShiftToday(ErpTenantGuard.requireCommunityId(principal), me).map(s -> {
            boolean in = s.getActualStart() != null && s.getActualEnd() == null;
            java.time.Instant end = s.getActualEnd() != null ? s.getActualEnd() : java.time.Instant.now();
            long minutes = s.getActualStart() == null ? 0 : Math.max(0, java.time.Duration.between(s.getActualStart(), end).toMinutes());
            return new MyShiftStatus(in, in ? s.getActualStart() : null, minutes);
        }).orElse(new MyShiftStatus(false, null, 0)));
    }

    @PostMapping("/clock-in")
    public ResponseEntity<StaffShift> clockIn(@RequestBody(required = false) ClockRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long callerId = ErpTenantGuard.requireUserId(principal);
        Long targetStaffId = (ErpTenantGuard.isCommunityStaff(principal) && req != null && req.staffUserId() != null)
                ? req.staffUserId() : callerId;
        return ResponseEntity.ok(service.clockIn(ErpTenantGuard.requireCommunityId(principal), targetStaffId, callerId));
    }

    @PostMapping("/clock-out")
    public ResponseEntity<StaffShift> clockOut(@RequestBody(required = false) ClockRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long callerId = ErpTenantGuard.requireUserId(principal);
        Long targetStaffId = (ErpTenantGuard.isCommunityStaff(principal) && req != null && req.staffUserId() != null)
                ? req.staffUserId() : callerId;
        return ResponseEntity.ok(service.clockOut(ErpTenantGuard.requireCommunityId(principal), targetStaffId));
    }

    @PostMapping("/mark")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<StaffShift> mark(@RequestBody MarkAttendanceRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.markAttendance(ErpTenantGuard.requireCommunityId(principal),
            req.staffUserId(), req.status(), ErpTenantGuard.requireUserId(principal), req.notes()));
    }

    @GetMapping("/report")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<List<StaffShiftView>> report(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(names.shifts(service.getReport(ErpTenantGuard.requireCommunityId(principal), from, to)));
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<Map<AttendanceStatus, Long>> summary(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(service.getSummary(ErpTenantGuard.requireCommunityId(principal), from, to));
    }

    @PostMapping("/leave")
    public ResponseEntity<StaffLeaveRequest> applyLeave(@RequestBody LeaveRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long callerId = ErpTenantGuard.requireUserId(principal);
        Long targetStaffId = (ErpTenantGuard.isCommunityStaff(principal) && req != null && req.staffUserId() != null)
                ? req.staffUserId() : callerId;
        return ResponseEntity.status(201).body(service.createLeaveRequest(ErpTenantGuard.requireCommunityId(principal),
            targetStaffId, req.leaveType(), req.fromDate(), req.toDate(), req.reason()));
    }

    @PutMapping("/leave/{id}/review")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<StaffLeaveRequest> reviewLeave(@PathVariable Long id,
            @RequestBody LeaveReviewRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long expectedCid = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(service.reviewLeave(id, ErpTenantGuard.requireUserId(principal), req.approved(), req.notes(), expectedCid));
    }

    @GetMapping("/leave/pending")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<List<StaffLeaveView>> pendingLeaves(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(names.leaves(service.getPendingLeaves(ErpTenantGuard.requireCommunityId(principal))));
    }

    record ClockRequest(Long staffUserId) {}
    record MarkAttendanceRequest(Long staffUserId, AttendanceStatus status, String notes) {}
    record LeaveRequest(Long staffUserId, LeaveType leaveType, LocalDate fromDate, LocalDate toDate, String reason) {}
    record LeaveReviewRequest(boolean approved, String notes) {}
}
