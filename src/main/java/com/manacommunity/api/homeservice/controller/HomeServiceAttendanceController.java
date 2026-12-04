package com.manacommunity.api.homeservice.controller;

import com.manacommunity.api.homeservice.dto.HomeServiceAttendanceRequest;
import com.manacommunity.api.homeservice.dto.MonthlyBillCalculationResult;
import com.manacommunity.api.homeservice.model.entity.HomeServiceAttendanceEntity;
import com.manacommunity.api.homeservice.service.HomeServiceAttendanceAndBillingService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;

@RestController("homeServiceAttendanceController")
@RequestMapping("/api/v1/home-services/attendance")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class HomeServiceAttendanceController {
    private final HomeServiceAttendanceAndBillingService attendanceService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping("/mark")
    public ResponseEntity<HomeServiceAttendanceEntity> markAttendance(@RequestBody HomeServiceAttendanceRequest req,
                                                                        @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(attendanceService.markAttendance(req, requireUser(principal)));
    }

    @GetMapping("/booking/{bookingId}")
    public ResponseEntity<List<HomeServiceAttendanceEntity>> getHistory(@PathVariable String bookingId,
                                                                         @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(attendanceService.getAttendanceHistory(bookingId, requireUser(principal)));
    }

    @GetMapping("/booking/{bookingId}/bill")
    public ResponseEntity<MonthlyBillCalculationResult> getMonthlyBill(
            @PathVariable String bookingId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(attendanceService.calculateMonthlyBill(bookingId, from, to, requireUser(principal)));
    }

    private AppUser requireUser(UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        return loggedInUserService.resolve(principal);
    }
}
