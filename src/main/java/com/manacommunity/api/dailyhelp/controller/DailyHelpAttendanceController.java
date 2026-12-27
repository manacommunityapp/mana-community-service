package com.manacommunity.api.dailyhelp.controller;

import com.manacommunity.api.dailyhelp.dto.DailyHelpDtos.*;
import com.manacommunity.api.dailyhelp.service.DailyHelpAttendanceService;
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

@RestController
@RequestMapping("/api/daily-help")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','STAFF')")
@RequiredArgsConstructor
public class DailyHelpAttendanceController {

    private final DailyHelpAttendanceService attendanceService;

    @PostMapping("/workers/affiliate")
    public ResponseEntity<CrossSocietyStaffProfileDto> registerMultiSocietyWorker(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody MultiSocietyAffiliationRequest request) {
        request.setCommunityId(ErpTenantGuard.resolveScopedCommunityId(principal, request.getCommunityId()));
        return ResponseEntity.ok(attendanceService.registerMultiSocietyWorker(request));
    }

    @GetMapping("/workers/{staffUuid}/profile")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CrossSocietyStaffProfileDto> getCrossSocietyProfile(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String staffUuid) {
        ErpTenantGuard.requirePrincipal(principal);
        return ResponseEntity.ok(attendanceService.getPublicCrossSocietyProfile(staffUuid));
    }

    @PostMapping("/gate/entry")
    public ResponseEntity<StaffGateScanResultDto> recordGateEntry(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody StaffGateScanRequest request) {
        request.setCommunityId(ErpTenantGuard.resolveScopedCommunityId(principal, request.getCommunityId()));
        return ResponseEntity.ok(attendanceService.recordGateEntry(request));
    }

    @PostMapping("/gate/exit")
    public ResponseEntity<StaffGateScanResultDto> recordGateExit(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody StaffGateScanRequest request) {
        request.setCommunityId(ErpTenantGuard.resolveScopedCommunityId(principal, request.getCommunityId()));
        return ResponseEntity.ok(attendanceService.recordGateExit(request));
    }

    @PostMapping("/attendance/reconcile")
    public ResponseEntity<List<FlatAttendanceReconciliationDto>> reconcileGateDwell(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GateDwellIntervalDto dwell) {
        dwell.setCommunityId(ErpTenantGuard.resolveScopedCommunityId(principal, dwell.getCommunityId()));
        return ResponseEntity.ok(attendanceService.reconcileGateDwellSession(dwell));
    }

    @GetMapping("/attendance/history")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<FlatAttendanceReconciliationDto>> getFlatHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) Long flatId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        Long scopedCommunityId = ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        LocalDate resolvedEnd = endDate != null ? endDate : LocalDate.now();
        LocalDate resolvedStart = startDate != null ? startDate : resolvedEnd.minusDays(30);
        if (flatId != null) {
            return ResponseEntity.ok(attendanceService.getFlatAttendanceHistory(scopedCommunityId, flatId, resolvedStart, resolvedEnd));
        }
        return ResponseEntity.ok(attendanceService.getFlatAttendanceHistoryForUser(
                scopedCommunityId, principal != null ? principal.getId() : null, resolvedStart, resolvedEnd));
    }

    @PostMapping("/salary/settle")
    public ResponseEntity<MonthlySalarySettlementDto> settleMonthlySalary(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam Long contractId,
            @RequestParam String billingMonth) {
        ErpTenantGuard.requireSameCommunity(principal, attendanceService.resolveContractCommunityId(contractId));
        return ResponseEntity.ok(attendanceService.calculateMonthlySalarySettlement(contractId, billingMonth));
    }
}
