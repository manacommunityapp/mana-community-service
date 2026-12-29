package com.manacommunity.api.finance.controller;

import com.manacommunity.api.finance.dto.*;
import com.manacommunity.api.finance.service.SocietyFinanceService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

import static com.manacommunity.api.constants.permissions.AdminPermissions.VIEW_ADMIN;

@RestController
@RequestMapping({"/api/finance", "/api/v1/finance"})
@RequiredArgsConstructor
public class SocietyFinanceController {

    private final SocietyFinanceService service;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @GetMapping("/dashboard-summary")
    public ResponseEntity<SocietyDashboardSummaryDto> dashboardSummary(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getDashboardSummary(resolveCommunityId(principal, user)));
    }

    @GetMapping("/expenses")
    public ResponseEntity<List<SocietyExpenseDto>> listExpenses(
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getExpenses(resolveCommunityId(principal, user), status));
    }

    @PostMapping("/expenses")
    public ResponseEntity<SocietyExpenseDto> createExpense(
            @Valid @RequestBody CreateSocietyExpenseDto dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireRecorder(principal);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.createExpense(resolveCommunityId(principal, user), dto, user));
    }

    @PostMapping("/expenses/{id}/verify")
    public ResponseEntity<SocietyExpenseDto> verifyExpense(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireRecorder(principal);
        AppUser user = loggedInUserService.resolve(principal);
        String notes = body != null ? body.get("notes") : null;
        return ResponseEntity.ok(service.verifyExpense(
                id, notes, user, resolveCommunityId(principal, user), isSuperAdmin(principal)));
    }

    @PostMapping("/expenses/{id}/approve")
    public ResponseEntity<SocietyExpenseDto> approveExpense(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireApprover(principal);
        AppUser user = loggedInUserService.resolve(principal);
        String notes = body != null ? body.get("notes") : null;
        return ResponseEntity.ok(service.approveExpense(
                id, notes, user, resolveCommunityId(principal, user), isSuperAdmin(principal)));
    }

    @PostMapping("/expenses/{id}/disburse")
    public ResponseEntity<SocietyExpenseDto> disburseExpense(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireApprover(principal);
        AppUser user = loggedInUserService.resolve(principal);
        String utr = body != null ? body.get("utrReference") : null;
        String method = body != null ? body.get("paymentMethod") : null;
        return ResponseEntity.ok(service.disburseExpense(
                id, utr, method, resolveCommunityId(principal, user), isSuperAdmin(principal)));
    }

    private Long resolveCommunityId(UserPrincipal principal, AppUser user) {
        if (principal != null && principal.getCommunityId() != null) {
            return principal.getCommunityId();
        }
        if (user != null && user.getCommunity() != null) {
            return user.getCommunity().getId();
        }
        return com.manacommunity.api.rbac.service.ErpTenantGuard.requireCommunityId(principal);
    }

    private boolean isSuperAdmin(UserPrincipal principal) {
        return principal != null && principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    @GetMapping("/chart-of-accounts")
    public ResponseEntity<List<Map<String, Object>>> chartOfAccounts(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getChartOfAccounts(resolveCommunityId(principal, user)));
    }

    @GetMapping("/ledger-entries")
    public ResponseEntity<List<Map<String, Object>>> ledgerEntries(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getLedgerEntries(resolveCommunityId(principal, user)));
    }

    @GetMapping("/reports/income-expenditure")
    public ResponseEntity<Map<String, Object>> incomeExpenditure(
            @RequestParam(required = false) String year,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getIncomeExpenseStatement(resolveCommunityId(principal, user), year));
    }

    @GetMapping("/reports/balance-sheet")
    public ResponseEntity<Map<String, Object>> balanceSheet(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getBalanceSheet(resolveCommunityId(principal, user)));
    }

    @GetMapping("/reports/gst-summary")
    public ResponseEntity<Map<String, Object>> gstSummary(
            @RequestParam(required = false) String month,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getGstSummary(resolveCommunityId(principal, user), month));
    }

    @GetMapping("/reports/cash-book")
    public ResponseEntity<Map<String, Object>> cashBook(
            @RequestParam(required = false) java.time.LocalDate from,
            @RequestParam(required = false) java.time.LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getCashBook(resolveCommunityId(principal, user), from, to));
    }

    @GetMapping("/reports/bank-book")
    public ResponseEntity<Map<String, Object>> bankBook(
            @RequestParam(required = false) java.time.LocalDate from,
            @RequestParam(required = false) java.time.LocalDate to,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getBankBook(resolveCommunityId(principal, user), from, to));
    }

    // ── Vendor Bills ──────────────────────────────────────────────

    @GetMapping("/vendor-bills")
    public ResponseEntity<List<SocietyVendorBillDto>> listVendorBills(
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_ADMIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.getVendorBills(resolveCommunityId(principal, user), status));
    }

    @PostMapping("/vendor-bills")
    public ResponseEntity<SocietyVendorBillDto> createVendorBill(
            @Valid @RequestBody CreateSocietyVendorBillDto dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireRecorder(principal);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.createVendorBill(resolveCommunityId(principal, user), dto, user));
    }

    @PostMapping("/vendor-bills/{id}/approve")
    public ResponseEntity<SocietyVendorBillDto> approveVendorBill(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireApprover(principal);
        AppUser user = loggedInUserService.resolve(principal);
        String notes = body != null ? body.get("notes") : null;
        return ResponseEntity.ok(service.approveVendorBill(id, notes, user, resolveCommunityId(principal, user)));
    }

    @PostMapping("/vendor-bills/{id}/pay")
    public ResponseEntity<SocietyVendorBillDto> payVendorBill(
            @PathVariable Long id,
            @Valid @RequestBody PaySocietyVendorBillDto dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireApprover(principal);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.payVendorBill(id, dto, resolveCommunityId(principal, user)));
    }

    // ── Invoice Payment Recording ─────────────────────────────────

    @PostMapping("/invoices/record-payment")
    public ResponseEntity<Map<String, Object>> recordInvoicePayment(
            @Valid @RequestBody RecordInvoicePaymentDto dto,
            @AuthenticationPrincipal UserPrincipal principal) {
        com.manacommunity.api.finance.service.FinanceRoles.requireRecorder(principal);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(service.recordInvoicePayment(resolveCommunityId(principal, user), dto));
    }
}
