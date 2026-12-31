package com.manacommunity.api.accounting.controller;

import com.manacommunity.api.accounting.dto.AccountingDtos.*;
import com.manacommunity.api.accounting.service.ImmutableAuditChainService;
import com.manacommunity.api.accounting.service.StatutoryTaxRuleService;
import com.manacommunity.api.accounting.service.TallySyncService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.rbac.service.CrossSocietyTenantGuard;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accounting")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'FINANCE_MGMT_ADMIN')")
public class StatutoryAccountingController {

    private final StatutoryTaxRuleService taxRuleService;
    private final ImmutableAuditChainService auditChainService;
    private final TallySyncService tallySyncService;
    private final CrossSocietyTenantGuard tenantGuard;

    // ── Versioned GST & TDS Rule Engine ───────────────────────────────────────

    /** The published rates, the same for every society. */
    @GetMapping("/tax-rules")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'FINANCE_MGMT_ADMIN', 'COMMUNITY_ADMIN')")
    public ResponseEntity<List<TaxRuleVersionDto>> listTaxRules(
            @RequestParam(required = false) String ruleFamily,
            @RequestParam(required = false) String fyCode) {
        return ResponseEntity.ok(taxRuleService.listRuleVersions(ruleFamily, fyCode));
    }

    /** Tax rules apply to every community, so only the platform team may publish them. */
    @PostMapping("/tax-rules")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<TaxRuleVersionDto> publishTaxRule(@RequestBody PublishTaxRuleRequest request) {
        return ResponseEntity.ok(taxRuleService.publishRuleVersion(request));
    }

    @PostMapping("/gst/calculate")
    public ResponseEntity<MaintenanceGstResult> calculateMaintenanceGst(@RequestBody MaintenanceGstRequest request) {
        tenantGuard.assertMatchesActiveTenant(request.societyId());
        return ResponseEntity.ok(taxRuleService.calculateMaintenanceGst(request));
    }

    @PostMapping("/tds/calculate")
    public ResponseEntity<VendorTdsResult> calculateVendorTds(@RequestBody VendorTdsRequest request) {
        tenantGuard.assertMatchesActiveTenant(request.societyId());
        return ResponseEntity.ok(taxRuleService.calculateVendorTds(request));
    }

    @PostMapping("/recalculate")
    public ResponseEntity<RecalculationBatchDto> recalculateMidFy(@RequestBody RecalculateTaxRequest request) {
        tenantGuard.assertMatchesActiveTenant(request.societyId());
        return ResponseEntity.ok(taxRuleService.recalculateRange(request));
    }

    // ── Hash-Chained Immutable Audit Ledger ───────────────────────────────────

    @GetMapping("/audit-chain/entries")
    public ResponseEntity<Page<AuditLedgerEntryDto>> listAuditEntries(
            @RequestParam long societyId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        tenantGuard.assertMatchesActiveTenant(societyId);
        return ResponseEntity.ok(auditChainService.listEntries(societyId, boundedPage(page, size)));
    }

    @PostMapping("/audit-chain/post")
    public ResponseEntity<TallyOutboxItemDto> postToAuditChainAndTallyOutbox(
            @RequestBody PostAuditEntryRequest request,
            @RequestParam(required = false) String companyName) {
        tenantGuard.assertMatchesActiveTenant(request.societyId());
        return ResponseEntity.ok(tallySyncService.postAndEnqueueCloudVoucher(request, companyName));
    }

    @GetMapping("/audit-chain/verify")
    public ResponseEntity<AuditChainVerificationDto> verifyAuditChain(@RequestParam long societyId) {
        tenantGuard.assertMatchesActiveTenant(societyId);
        return ResponseEntity.ok(auditChainService.verifyChain(societyId));
    }

    // ── Conflict-Safe Bidirectional Tally Sync ────────────────────────────────

    @GetMapping("/tally-sync/summary")
    public ResponseEntity<TallySyncSummaryDto> getTallySummary(@RequestParam long societyId) {
        tenantGuard.assertMatchesActiveTenant(societyId);
        return ResponseEntity.ok(tallySyncService.getSummary(societyId));
    }

    @GetMapping("/tally-sync/outbox")
    public ResponseEntity<Page<TallyOutboxItemDto>> getTallyOutbox(
            @RequestParam long societyId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        tenantGuard.assertMatchesActiveTenant(societyId);
        return ResponseEntity.ok(tallySyncService.getPendingOutbox(societyId, boundedPage(page, size)));
    }

    @PostMapping("/tally-sync/ack")
    public ResponseEntity<Void> acknowledgeTallyPush(@RequestBody TallyAckRequest request) {
        tenantGuard.assertMatchesActiveTenant(request.societyId());
        tallySyncService.acknowledgeOutbox(request);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/tally-sync/inbound")
    public ResponseEntity<Map<String, Object>> ingestInboundFromTally(@RequestBody TallyInboundSyncRequest request) {
        tenantGuard.assertMatchesActiveTenant(request.societyId());
        return ResponseEntity.ok(tallySyncService.ingestInboundFromTally(request));
    }

    @GetMapping("/tally-sync/conflicts")
    public ResponseEntity<Page<TallySyncConflictDto>> listConflicts(
            @RequestParam long societyId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        tenantGuard.assertMatchesActiveTenant(societyId);
        return ResponseEntity.ok(tallySyncService.listOpenConflicts(societyId, boundedPage(page, size)));
    }

    @PostMapping("/tally-sync/conflicts/{conflictId}/resolve")
    public ResponseEntity<Void> resolveConflict(
            @PathVariable String conflictId,
            @RequestBody ResolveConflictRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        tenantGuard.assertMatchesActiveTenant(request.societyId());
        Long userId = principal != null ? principal.getId() : null;
        tallySyncService.resolveConflict(conflictId, request, userId);
        return ResponseEntity.ok().build();
    }

    private static PageRequest boundedPage(int page, int size) {
        if (page < 0 || size < 1) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                "page must be non-negative and size must be positive");
        return PageRequest.of(page, Math.min(size, 100));
    }
}
