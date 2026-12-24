package com.manacommunity.api.staff.controller;

import com.manacommunity.api.staff.entity.StaffLeave;
import com.manacommunity.api.staff.service.StaffLeaveService;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

    private final StaffLeaveService staffLeaveService;

    @PostMapping
    public ResponseEntity<StaffLeave> markLeave(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody LeaveRequest request) {
        StaffLeave leave = staffLeaveService.markLeave(
                principal, request.staffId(), request.leaveDate(), request.reason());
        return ResponseEntity.status(HttpStatus.CREATED).body(leave);
    }

    @GetMapping("/{staffId}")
    public ResponseEntity<List<StaffLeave>> getLeaves(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long staffId,
            @RequestParam(required = false) YearMonth month) {
        return ResponseEntity.ok(staffLeaveService.getLeaves(principal, staffId, month));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> cancelLeave(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        staffLeaveService.cancelLeave(principal, id);
        return ResponseEntity.noContent().build();
    }

    public record LeaveRequest(@NotNull Long staffId, @NotNull LocalDate leaveDate, String reason) {
    }
}
