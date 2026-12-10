package com.manacommunity.api.hrm.controller;

import com.manacommunity.api.hrm.entity.HrEmployee;
import com.manacommunity.api.hrm.entity.HrShiftSwapRequest;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.hrm.service.HrShiftSwapService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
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
@RequestMapping("/api/v1/hr/shifts/swap")
@RequiredArgsConstructor
public class HrShiftSwapController {

    private final HrShiftSwapService swapService;
    private final HrEmployeeService employeeService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping("/request")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HrShiftSwapRequest> requestSwap(
            @RequestParam Long orgId,
            @RequestParam(required = false) Long targetEmployeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate myShiftDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate targetShiftDate,
            @RequestParam(required = false) String reason,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        HrEmployee requester = employeeService.findByOrgAndManaUser(orgId, user.getId());
        Long resolvedTargetId = targetEmployeeId != null
                ? targetEmployeeId
                : body != null && body.get("targetEmployeeId") != null ? Long.valueOf(body.get("targetEmployeeId").toString()) : null;
        LocalDate resolvedMyDate = myShiftDate != null ? myShiftDate
                : body != null && body.get("requesterShiftDate") != null ? LocalDate.parse(body.get("requesterShiftDate").toString())
                : body != null && body.get("myShiftDate") != null ? LocalDate.parse(body.get("myShiftDate").toString()) : null;
        LocalDate resolvedTargetDate = targetShiftDate != null ? targetShiftDate
                : body != null && body.get("targetShiftDate") != null ? LocalDate.parse(body.get("targetShiftDate").toString()) : null;
        String resolvedReason = reason != null ? reason
                : body != null && body.get("reason") != null ? body.get("reason").toString() : null;
        if (resolvedTargetId == null || resolvedMyDate == null || resolvedTargetDate == null) {
            throw new IllegalArgumentException("targetEmployeeId, myShiftDate/requesterShiftDate, and targetShiftDate are required");
        }
        return ResponseEntity.ok(swapService.requestSwap(
                orgId, requester.getId(), resolvedTargetId, resolvedMyDate, resolvedTargetDate, resolvedReason));
    }

    @PostMapping("/{swapId}/colleague-respond")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HrShiftSwapRequest> colleagueRespond(
            @PathVariable Long swapId,
            @RequestParam Long orgId,
            @RequestParam boolean accepted,
            @RequestParam(required = false) String rejectionReason,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        HrEmployee responder = employeeService.findByOrgAndManaUser(orgId, user.getId());
        return ResponseEntity.ok(swapService.colleagueRespond(orgId, swapId, responder.getId(), accepted, rejectionReason));
    }

    @PostMapping("/{swapId}/manager-approve")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<HrShiftSwapRequest> managerApprove(
            @PathVariable Long swapId,
            @RequestParam Long orgId,
            @RequestParam boolean approved,
            @RequestParam(required = false) String reason,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyManagerAccess(orgId, user.getId());
        return ResponseEntity.ok(swapService.managerRespond(orgId, swapId, approved, user.getId(), reason));
    }

    @GetMapping("/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrShiftSwapRequest>> getMySwapRequests(
            @RequestParam Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        HrEmployee employee = employeeService.findByOrgAndManaUser(orgId, user.getId());
        return ResponseEntity.ok(swapService.getMySwapRequests(employee.getId()));
    }

    @GetMapping("/incoming")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrShiftSwapRequest>> getIncomingSwapRequests(
            @RequestParam Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        HrEmployee employee = employeeService.findByOrgAndManaUser(orgId, user.getId());
        return ResponseEntity.ok(swapService.getIncomingSwapRequests(employee.getId()));
    }

    @GetMapping("/organizations/{orgId}/pending")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<HrShiftSwapRequest>> getPendingManagerApprovals(
            @PathVariable Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        employeeService.verifyManagerAccess(orgId, user.getId());
        return ResponseEntity.ok(swapService.getPendingManagerApprovals(orgId));
    }
}
