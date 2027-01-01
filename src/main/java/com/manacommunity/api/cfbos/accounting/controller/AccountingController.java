package com.manacommunity.api.cfbos.accounting.controller;

import com.manacommunity.api.cfbos.accounting.dto.*;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.entity.JournalEntry;
import com.manacommunity.api.cfbos.accounting.service.*;
import com.manacommunity.api.constants.permissions.AdminPermissions;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.service.PermissionCheckService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/cfbos/v1/accounting")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('Manage Finance') or hasAuthority('Admin') or hasAuthority('Finance Admin')")
public class AccountingController {

    private final AccountingEngine accountingEngine;
    private final ChartOfAccountsService chartOfAccountsService;
    private final JournalEntryService journalEntryService;
    private final FiscalYearService fiscalYearService;
    private final TrialBalanceService trialBalanceService;
    private final FinancialReportService financialReportService;
    private final PermissionCheckService permissionCheckService;

    @Autowired(required = false)
    private CfbosChartOfAccountsInitializer chartOfAccountsInitializer;

    @Autowired(required = false)
    private LedgerBackfillService ledgerBackfillService;

    @Autowired(required = false)
    private CentralAccountingReconciliationService reconciliationService;

    @GetMapping("/reconciliation-report")
    public ResponseEntity<CentralAccountingReconciliationService.ReconciliationReport> getReconciliationReport(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        Long scoped = com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(reconciliationService.generateReconciliationReport(scoped));
    }

    @PostMapping("/reconcile")
    public ResponseEntity<CentralAccountingReconciliationService.ReconcileActionResult> reconcileCommunityAccounting(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        Long scoped = com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(reconciliationService.reconcileCommunity(scoped));
    }

    @PostMapping("/initialize")
    public ResponseEntity<CfbosChartOfAccountsInitializer.InitializationResult> initializeCommunityBooks(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        Long scoped = com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(chartOfAccountsInitializer.ensureInitialized(scoped));
    }

    @PostMapping("/backfill-legacy")
    public ResponseEntity<LedgerBackfillService.BackfillResult> backfillLegacyLedger(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        Long scoped = com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, communityId);
        return ResponseEntity.ok(ledgerBackfillService.backfillCommunityLegacyEntries(scoped));
    }

    @GetMapping("/accounts")
    public ResponseEntity<List<AccountTreeNodeDto>> getAccountTree(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(chartOfAccountsService.getAccountTree(
                com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, communityId)));
    }

    @PostMapping("/accounts")
    public ResponseEntity<AccountDto> createAccount(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestBody AccountDto dto) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(chartOfAccountsService.createAccount(dto,
                com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, communityId)));
    }

    @GetMapping("/accounts/{id}")
    public ResponseEntity<AccountDto> getAccount(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(chartOfAccountsService.getAccount(id));
    }

    @PostMapping("/journal-entries")
    public ResponseEntity<JournalEntryDto> createJournalEntry(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody JournalEntryRequest request) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        // The books written to are the caller's own, whatever community the request names.
        request.setCommunityId(com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, request.getCommunityId()));
        // An entry typed in by hand stands for itself; it cannot take the place of a bill's or an expense's own posting.
        request.setSourceDocumentId(null);
        JournalEntry entry = accountingEngine.createAndPostJournalEntry(request);
        return ResponseEntity.ok(journalEntryService.getById(entry.getId()));
    }

    @GetMapping("/journal-entries")
    public ResponseEntity<Page<JournalEntryDto>> listJournalEntries(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Pageable pageable) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(journalEntryService.list(
                com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, communityId), from, to, pageable));
    }

    @GetMapping("/journal-entries/{id}")
    public ResponseEntity<JournalEntryDto> getJournalEntry(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(journalEntryService.getById(id));
    }

    @PostMapping("/journal-entries/{id}/reverse")
    public ResponseEntity<JournalEntryDto> reverseJournalEntry(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestParam String reason) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        JournalEntry reversal = accountingEngine.reverseJournalEntry(id, reason);
        return ResponseEntity.ok(journalEntryService.getById(reversal.getId()));
    }

    @GetMapping("/fiscal-years")
    public ResponseEntity<List<FiscalYearDto>> getFiscalYears(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(fiscalYearService.getAll(
                com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, communityId)));
    }

    @PostMapping("/fiscal-years")
    public ResponseEntity<FiscalYearDto> createFiscalYear(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestBody FiscalYearDto dto) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(fiscalYearService.create(dto,
                com.manacommunity.api.rbac.service.ErpTenantGuard.resolveScopedCommunityId(principal, communityId)));
    }

    @GetMapping("/trial-balance")
    public ResponseEntity<TrialBalanceDto> getTrialBalance(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam Long fiscalYearId) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(trialBalanceService.generate(fiscalYearId));
    }

    @PostMapping("/fiscal-years/{id}/close")
    public ResponseEntity<java.util.Map<String, Object>> closeFiscalYear(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        Long userId = principal != null ? principal.getUserId() : null;
        return ResponseEntity.ok(fiscalYearService.closeFiscalYearAndRollover(id, userId));
    }

    @GetMapping("/reports/profit-and-loss")
    public ResponseEntity<FinancialReportService.ProfitAndLoss> getProfitAndLoss(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam Long fiscalYearId) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(financialReportService.generateProfitAndLoss(fiscalYearId));
    }

    @GetMapping("/reports/balance-sheet")
    public ResponseEntity<FinancialReportService.BalanceSheet> getBalanceSheet(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam Long fiscalYearId) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(financialReportService.generateBalanceSheet(fiscalYearId));
    }

    @GetMapping("/reports/cash-book")
    public ResponseEntity<FinancialReportService.CashBookReport> getCashBook(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam Long fiscalYearId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(financialReportService.generateCashOrBankBook(fiscalYearId, false, from, to));
    }

    @GetMapping("/reports/bank-book")
    public ResponseEntity<FinancialReportService.CashBookReport> getBankBook(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam Long fiscalYearId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        permissionCheckService.requireAnyPermission(principal, AdminPermissions.VIEW_ADMIN);
        return ResponseEntity.ok(financialReportService.generateCashOrBankBook(fiscalYearId, true, from, to));
    }
}
