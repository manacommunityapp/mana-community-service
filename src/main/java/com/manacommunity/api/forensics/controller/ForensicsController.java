package com.manacommunity.api.forensics.controller;

import com.manacommunity.api.forensics.dto.ForensicsDtos.*;
import com.manacommunity.api.forensics.service.BitemporalLedgerService;
import com.manacommunity.api.forensics.service.WormAuditAnchorService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/forensics")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_MGMT_ADMIN','FINANCE_MANAGER','TREASURER','ACCOUNTANT','ESTATE_MANAGER')")
public class ForensicsController {

    private final BitemporalLedgerService ledgerService;
    private final WormAuditAnchorService wormAuditService;

    // ── Bitemporal Event-Sourced Ledger & Point-in-Time Reconstruction ───────

    @PostMapping("/ledger/events")
    public ResponseEntity<BitemporalLedgerEventDto> appendLedgerEvent(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody AppendLedgerEventRequest request) {
        ErpTenantGuard.resolveScopedCommunityId(principal, request.societyId());
        return ResponseEntity.ok(ledgerService.appendEvent(request));
    }

    @GetMapping("/ledger/events")
    public ResponseEntity<List<BitemporalLedgerEventDto>> listFlatEvents(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long societyId,
            @RequestParam long flatId) {
        long scopedSocietyId = ErpTenantGuard.resolveScopedCommunityId(principal, societyId);
        return ResponseEntity.ok(ledgerService.listFlatEvents(scopedSocietyId, flatId));
    }

    @PostMapping("/ledger/checkpoints")
    public ResponseEntity<LedgerCheckpointDto> createCheckpoint(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long societyId,
            @RequestParam long flatId,
            @RequestParam LocalDate checkpointDate,
            @RequestParam(required = false) Instant recordedCutoff) {
        long scopedSocietyId = ErpTenantGuard.resolveScopedCommunityId(principal, societyId);
        return ResponseEntity.ok(ledgerService.createCheckpoint(scopedSocietyId, flatId, checkpointDate, recordedCutoff));
    }

    @PostMapping("/ledger/time-travel")
    public ResponseEntity<TimeTravelReconstructionDto> reconstructAtPointInTime(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody TimeTravelQueryRequest request) {
        ErpTenantGuard.resolveScopedCommunityId(principal, request.societyId());
        return ResponseEntity.ok(ledgerService.reconstructAtPointInTime(request));
    }

    @PostMapping("/ledger/seed-b902")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<TimeTravelReconstructionDto> seedB902Scenario(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long societyId) {
        long scopedSocietyId = ErpTenantGuard.resolveScopedCommunityId(principal, societyId);
        return ResponseEntity.ok(ledgerService.seedFlatB902Scenario(scopedSocietyId));
    }

    // ── Tamper-Proof WORM Audit Logs & External Merkle Anchoring ────────────

    @PostMapping("/audit/events")
    public ResponseEntity<WormAuditEventDto> recordSensitiveAction(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody RecordSensitiveAuditRequest request) {
        ErpTenantGuard.resolveScopedCommunityId(principal, request.societyId());
        return ResponseEntity.ok(wormAuditService.recordSensitiveAction(request));
    }

    @GetMapping("/audit/events")
    public ResponseEntity<List<WormAuditEventDto>> listAuditEvents(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long societyId) {
        long scopedSocietyId = ErpTenantGuard.resolveScopedCommunityId(principal, societyId);
        return ResponseEntity.ok(wormAuditService.listAuditEvents(scopedSocietyId));
    }

    @PostMapping("/audit/anchors")
    public ResponseEntity<ExternalMerkleAnchorDto> anchorMerkleBatch(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long societyId) {
        long scopedSocietyId = ErpTenantGuard.resolveScopedCommunityId(principal, societyId);
        return ResponseEntity.ok(wormAuditService.anchorMerkleBatch(scopedSocietyId));
    }

    @GetMapping("/audit/anchors")
    public ResponseEntity<List<ExternalMerkleAnchorDto>> listAnchors(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long societyId) {
        long scopedSocietyId = ErpTenantGuard.resolveScopedCommunityId(principal, societyId);
        return ResponseEntity.ok(wormAuditService.listAnchors(scopedSocietyId));
    }

    @GetMapping("/audit/verify")
    public ResponseEntity<ForensicVerificationReportDto> verifyIntegrity(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam long societyId) {
        long scopedSocietyId = ErpTenantGuard.resolveScopedCommunityId(principal, societyId);
        return ResponseEntity.ok(wormAuditService.verifyIntegrity(scopedSocietyId));
    }

    @PostMapping("/audit/simulate-tamper")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ForensicVerificationReportDto> simulateRogueDbaTamper(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody SimulateDbaTamperRequest request) {
        ErpTenantGuard.resolveScopedCommunityId(principal, request.societyId());
        return ResponseEntity.ok(wormAuditService.simulateRogueDbaTamper(request));
    }
}
