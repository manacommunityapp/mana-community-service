package com.manacommunity.api.finance.controller;

import com.manacommunity.api.finance.dto.CreateSocietyExpenseDto;
import com.manacommunity.api.finance.service.SocietyFinanceService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static com.manacommunity.api.constants.permissions.AdminPermissions.VIEW_ADMIN;

@RestController
@RequestMapping({"/api/api/finance", "/api/api/v1/finance"})
@RequiredArgsConstructor
public class SocietyFinanceAliasController {

    private final SocietyFinanceService service;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @GetMapping("/dashboard-summary")
    public ResponseEntity<?> dashboardSummary(@AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getDashboardSummary(resolveCommunityId(principal, user)));
    }

    @GetMapping("/expenses")
    public ResponseEntity<?> listExpenses(
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getExpenses(resolveCommunityId(principal, user), status));
    }

    @PostMapping("/expenses")
    public ResponseEntity<?> createExpense(
            @RequestBody CreateSocietyExpenseDto dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireRecorder(principal);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.createExpense(resolveCommunityId(principal, user), dto, user));
    }

    @RequestMapping(value = "/expenses/{id}/verify", method = {RequestMethod.POST, RequestMethod.PUT})
    public ResponseEntity<?> verifyExpense(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireRecorder(principal);
        AppUser user = loggedInUserService.resolve(principal);
        String notes = body != null ? body.get("notes") : null;
        return ResponseEntity.ok(service.verifyExpense(
                id, notes, user, resolveCommunityId(principal, user), isSuperAdmin(principal)));
    }

    @RequestMapping(value = "/expenses/{id}/approve", method = {RequestMethod.POST, RequestMethod.PUT})
    public ResponseEntity<?> approveExpense(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireApprover(principal);
        AppUser user = loggedInUserService.resolve(principal);
        String notes = body != null ? body.get("notes") : null;
        return ResponseEntity.ok(service.approveExpense(
                id, notes, user, resolveCommunityId(principal, user), isSuperAdmin(principal)));
    }

    @RequestMapping(value = "/expenses/{id}/disburse", method = {RequestMethod.POST, RequestMethod.PUT})
    public ResponseEntity<?> disburseExpense(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireApprover(principal);
        AppUser user = loggedInUserService.resolve(principal);
        String utr = body != null ? body.get("utr") : null;
        String method = body != null ? body.get("method") : null;
        return ResponseEntity.ok(service.disburseExpense(
                id, utr, method, resolveCommunityId(principal, user), isSuperAdmin(principal)));
    }

    private Long resolveCommunityId(UserPrincipal principal, AppUser user) {
        if (principal != null && principal.getCommunityId() != null) {
            return principal.getCommunityId();
        }
        return user != null && user.getCommunity() != null ? resolveCommunityId(principal, user) : null;
    }

    private boolean isSuperAdmin(UserPrincipal principal) {
        return principal != null && principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    @GetMapping("/chart-of-accounts")
    public ResponseEntity<?> chartOfAccounts(@AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getChartOfAccounts(resolveCommunityId(principal, user)));
    }

    @GetMapping("/ledger-entries")
    public ResponseEntity<?> ledgerEntries(@AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getLedgerEntries(resolveCommunityId(principal, user)));
    }

    @GetMapping("/reports/income-expenditure")
    public ResponseEntity<?> incomeExpenditure(
            @RequestParam(required = false) String year,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getIncomeExpenseStatement(resolveCommunityId(principal, user), year));
    }

    @GetMapping("/reports/balance-sheet")
    public ResponseEntity<?> balanceSheet(@AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getBalanceSheet(resolveCommunityId(principal, user)));
    }

    @GetMapping("/reports/gst-summary")
    public ResponseEntity<?> gstSummary(
            @RequestParam(required = false) String month,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getGstSummary(resolveCommunityId(principal, user), month));
    }

    @GetMapping("/invoices")
    public ResponseEntity<?> listInvoices(
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_IMPLEMENTED,
                "Society invoice listing is not configured on this route");
    }

    @PostMapping("/invoices")
    public ResponseEntity<?> createInvoice(
            @RequestBody Map<String, Object> dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_IMPLEMENTED,
                "Society invoice creation is not configured on this route");
    }

    @GetMapping("/vendors")
    public ResponseEntity<?> listVendors(@AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_IMPLEMENTED,
                "Society vendor listing is not configured on this route");
    }

    @PostMapping("/vendors")
    public ResponseEntity<?> createVendor(
            @RequestBody Map<String, Object> dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_IMPLEMENTED,
                "Society vendor creation is not configured on this route");
    }
}
