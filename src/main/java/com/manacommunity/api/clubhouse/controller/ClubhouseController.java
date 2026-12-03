package com.manacommunity.api.clubhouse.controller;

import com.manacommunity.api.clubhouse.dto.ClubhouseDtos.*;
import com.manacommunity.api.clubhouse.service.ClubhousePosService;
import com.manacommunity.api.clubhouse.service.GuestPassTurnstileService;
import com.manacommunity.api.rbac.service.CrossSocietyTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/clubhouse")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ClubhouseController {

    private final ClubhousePosService posService;
    private final GuestPassTurnstileService passService;
    private final CrossSocietyTenantGuard tenantGuard;
    private final LoggedInUserService loggedInUserService;

    // ── Clubhouse Café POS & Flat-Tab Settlement ──────────────────────────────

    @GetMapping("/pos/account")
    public ResponseEntity<FlatTabAccountDto> getFlatAccount(
            @RequestParam long societyId,
            @RequestParam long flatId,
            @RequestParam(required = false) String unitCode,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        return ResponseEntity.ok(posService.getOrProvisionAccount(societyId, flatId, unitCode));
    }

    @PostMapping("/pos/authorize")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<PosAuthorizationResponse> authorizePosOrder(
            @RequestBody PosOrderRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, request.societyId());
        return ResponseEntity.ok(posService.authorizeOrder(request));
    }

    @GetMapping("/pos/challenges")
    public ResponseEntity<List<PosTabChallengeDto>> listPendingChallenges(
            @RequestParam long societyId,
            @RequestParam long flatId,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        return ResponseEntity.ok(posService.listPendingChallenges(societyId, flatId));
    }

    @PostMapping("/pos/challenges/{challengeId}/approve")
    public ResponseEntity<PosAuthorizationResponse> resolvePushChallenge(
            @PathVariable UUID challengeId,
            @RequestBody ApproveChallengeRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        return ResponseEntity.ok(posService.resolvePushChallenge(challengeId, request));
    }

    @PostMapping("/pos/offline-sync")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<OfflineSyncResultDto> syncOfflineOrders(
            @RequestBody OfflineSyncBatchRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, request.societyId());
        return ResponseEntity.ok(posService.syncOfflineOrders(request));
    }

    @GetMapping("/pos/snapshot")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<OfflineTerminalSnapshotDto> getOfflineSnapshot(
            @RequestParam long societyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        return ResponseEntity.ok(posService.getOfflineTerminalSnapshot(societyId));
    }

    @GetMapping("/pos/orders")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF','FINANCE_ADMIN')")
    public ResponseEntity<List<PosOrderDto>> listPosOrders(
            @RequestParam long societyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        return ResponseEntity.ok(posService.listOrders(societyId));
    }

    @PostMapping("/pos/batches/reconcile")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_ADMIN','MANAGER')")
    public ResponseEntity<PosDailyBatchDto> reconcileDailyBatch(
            @RequestBody ReconcileBatchRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, request.societyId());
        return ResponseEntity.ok(posService.closeAndReconcileDailyBatch(request));
    }

    @GetMapping("/pos/batches")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_ADMIN','MANAGER')")
    public ResponseEntity<List<PosDailyBatchDto>> listDailyBatches(
            @RequestParam long societyId,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        return ResponseEntity.ok(posService.listBatches(societyId));
    }

    // ── Pool Guest Passes, Dynamic Pricing & Turnstile QR ────────────────────

    @PostMapping("/passes/quote")
    public ResponseEntity<GuestPassQuoteResponse> quoteGuestPasses(
            @RequestBody GuestPassQuoteRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, request.societyId());
        return ResponseEntity.ok(passService.quoteGuestPasses(request));
    }

    @PostMapping("/passes/issue")
    public ResponseEntity<IssueGuestPassesResponse> issueGuestPasses(
            @RequestBody IssueGuestPassesRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, request.societyId());
        return ResponseEntity.ok(passService.issueGuestPasses(request));
    }

    @GetMapping("/passes")
    public ResponseEntity<List<GuestAccessPassDto>> listFlatPasses(
            @RequestParam long societyId,
            @RequestParam long flatId,
            @RequestParam(required = false) String billingMonth,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        return ResponseEntity.ok(passService.listFlatPasses(societyId, flatId, billingMonth));
    }

    @PostMapping("/passes/{passId}/cancel")
    public ResponseEntity<GuestAccessPassDto> cancelGuestPass(
            @PathVariable UUID passId,
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        return ResponseEntity.ok(passService.cancelGuestPass(passId));
    }

    @PostMapping("/turnstile/validate")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','GUARD','STAFF','MANAGER')")
    public ResponseEntity<TurnstileValidateResponse> validateTurnstileScan(
            @RequestBody TurnstileValidateRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, request.societyId());
        return ResponseEntity.ok(passService.validateTurnstileScan(request));
    }

    private void assertSocietyAccess(UserPrincipal principal, long societyId) {
        tenantGuard.assertMatchesActiveTenant(societyId);
        AppUser caller = loggedInUserService.resolve(principal);
        if (caller.hasRole("SUPER_ADMIN")) {
            return;
        }
        Long callerCommunityId = principal != null && principal.getCommunityId() != null
                ? principal.getCommunityId()
                : (caller.getCommunity() != null ? caller.getCommunity().getId() : null);
        if (callerCommunityId == null || callerCommunityId.longValue() != societyId) {
            throw new AccessDeniedException("Clubhouse access denied for society " + societyId);
        }
    }
}
