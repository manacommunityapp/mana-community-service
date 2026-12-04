package com.manacommunity.api.staff.controller;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.staff.entity.StaffLeave;
import com.manacommunity.api.staff.repository.StaffLeaveRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

@RestController
@RequestMapping("/api/staff/leave")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class StaffLeaveController {

    private final StaffLeaveRepository repo;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<StaffLeave> markLeave(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody LeaveRequest request) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        Long userId = ErpTenantGuard.requireUserId(principal);
        StaffLeave leave = repo.save(StaffLeave.builder()
                .communityId(communityId)
                .staffId(request.getStaffId())
                .residentUserId(userId)
                .leaveDate(request.getLeaveDate())
                .reason(request.getReason())
                .build());
        return ResponseEntity.status(HttpStatus.CREATED).body(leave);
    }

    @GetMapping("/{staffId}")
    public ResponseEntity<List<StaffLeave>> getLeaves(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long staffId,
            @RequestParam(required = false) String month) {
        Long callerCid = ErpTenantGuard.isSuperAdmin(principal) ? null : ErpTenantGuard.requireCommunityId(principal);
        LocalDate start = month != null ? YearMonth.parse(month).atDay(1) : LocalDate.now().withDayOfMonth(1);
        LocalDate end = month != null ? YearMonth.parse(month).atEndOfMonth() : LocalDate.now();
        List<StaffLeave> leaves = repo.findByStaffIdAndLeaveDateBetweenOrderByLeaveDate(staffId, start, end);
        if (callerCid != null) {
            leaves = leaves.stream()
                    .filter(l -> callerCid.equals(l.getCommunityId()))
                    .toList();
        }
        return ResponseEntity.ok(leaves);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> cancelLeave(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        Long callerId = ErpTenantGuard.requireUserId(principal);
        repo.findById(id).ifPresent(l -> {
            ErpTenantGuard.requireSameCommunity(principal, l.getCommunityId());
            if (!ErpTenantGuard.isCommunityStaff(principal) && !callerId.equals(l.getResidentUserId())) {
                throw new AccessDeniedException("Only the creator or community staff may cancel this leave entry.");
            }
            l.setStatus("CANCELLED");
            repo.save(l);
        });
        return ResponseEntity.noContent().build();
    }

    @Data
    public static class LeaveRequest {
        private Long staffId;
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate leaveDate;
        private String reason;
    }
}
