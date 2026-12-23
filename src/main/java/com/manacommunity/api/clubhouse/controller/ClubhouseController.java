package com.manacommunity.api.clubhouse.controller;

import com.manacommunity.api.clubhouse.dto.ClubhouseDtos.*;
import com.manacommunity.api.clubhouse.service.ClubhouseFlatAccess;
import com.manacommunity.api.clubhouse.service.ClubhousePosService;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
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
    private final ClubhouseFlatAccess flatAccess;
    private final CommunityFlatRepository flatRepository;

    // ── Clubhouse Café POS & Flat-Tab Settlement ──────────────────────────────

    @GetMapping("/pos/account")
    public ResponseEntity<FlatTabAccountDto> getFlatAccount(
            @RequestParam long societyId,
            @RequestParam long flatId,
            @RequestParam(required = false) String unitCode,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        flatAccess.assertCounterOrResident(principal, loggedInUserService.resolve(principal), societyId, flatId);
        return ResponseEntity.ok(posService.getOrProvisionAccount(societyId, flatId, unitCode));
    }

    @PostMapping("/pos/authorize")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF')")
    public ResponseEntity<PosAuthorizationResponse> authorizePosOrder(
            @RequestBody PosOrderRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, request.societyId());
        flatAccess.assertFlatInSociety(request.societyId(), request.flatId());
        return ResponseEntity.ok(posService.authorizeOrder(request));
    }

    @GetMapping("/pos/challenges")
    public ResponseEntity<List<PosTabChallengeDto>> listPendingChallenges(
            @RequestParam long societyId,
            @RequestParam long flatId,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        flatAccess.assertResident(principal, loggedInUserService.resolve(principal), societyId, flatId);
        return ResponseEntity.ok(posService.listPendingChallenges(societyId, flatId));
    }

    @PostMapping("/pos/challenges/{challengeId}/approve")
    public ResponseEntity<PosAuthorizationResponse> resolvePushChallenge(
            @PathVariable UUID challengeId,
            @RequestBody ApproveChallengeRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        FlatScope scope = posService.challengeScope(challengeId);
        assertSocietyAccess(principal, scope.societyId());
        flatAccess.assertOwnFlat(caller, scope.societyId(), scope.flatId());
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

    /**
     * Approve or void an offline order that was held for review. Counter staff cannot decide on orders
     * their own counter sent; an admin or manager does.
     */
    @PostMapping("/pos/orders/{orderId}/review")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','FINANCE_ADMIN','MANAGER')")
    public ResponseEntity<PosOrderDto> reviewHeldOrder(
            @PathVariable UUID orderId,
            @RequestBody ReviewHeldOrderRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        long societyId = posService.orderSocietyId(orderId);
        assertSocietyAccess(principal, societyId);
        AppUser reviewer = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(posService.reviewHeldOrder(orderId, societyId, request, reviewer.getId()));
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
        flatAccess.assertResident(principal, loggedInUserService.resolve(principal), request.societyId(), request.flatId());
        return ResponseEntity.ok(passService.quoteGuestPasses(request));
    }

    @PostMapping("/passes/issue")
    public ResponseEntity<IssueGuestPassesResponse> issueGuestPasses(
            @RequestBody IssueGuestPassesRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, request.societyId());
        flatAccess.assertResident(principal, loggedInUserService.resolve(principal), request.societyId(), request.flatId());
        return ResponseEntity.ok(passService.issueGuestPasses(request));
    }

    @GetMapping("/passes")
    public ResponseEntity<List<GuestAccessPassDto>> listFlatPasses(
            @RequestParam long societyId,
            @RequestParam long flatId,
            @RequestParam(required = false) String billingMonth,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        flatAccess.assertResident(principal, loggedInUserService.resolve(principal), societyId, flatId);
        return ResponseEntity.ok(passService.listFlatPasses(societyId, flatId, billingMonth));
    }

    @PostMapping("/passes/{passId}/cancel")
    public ResponseEntity<GuestAccessPassDto> cancelGuestPass(
            @PathVariable UUID passId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        FlatScope scope = passService.passScope(passId);
        assertSocietyAccess(principal, scope.societyId());
        flatAccess.assertResident(principal, caller, scope.societyId(), scope.flatId());
        return ResponseEntity.ok(passService.cancelGuestPass(passId));
    }

    /** The counter that sent a charge to a resident's phone checks whether they answered. */
    @GetMapping("/pos/challenges/{challengeId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','BOOKINGS_ADMIN')")
    public ResponseEntity<PosTabChallengeDto> getChallenge(
            @PathVariable UUID challengeId,
            @AuthenticationPrincipal UserPrincipal principal) {
        FlatScope scope = posService.challengeScope(challengeId);
        assertSocietyAccess(principal, scope.societyId());
        return ResponseEntity.ok(posService.getChallenge(challengeId));
    }

    /** Only the flat's residents set its tab PIN. */
    @PutMapping("/pos/pin")
    public ResponseEntity<FlatTabAccountDto> setTabPin(
            @RequestBody SetTabPinRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, request.societyId());
        flatAccess.assertOwnFlat(loggedInUserService.resolve(principal), request.societyId(), request.flatId());
        return ResponseEntity.ok(posService.setTabPin(request.societyId(), request.flatId(), request.pin()));
    }

    /** The clubhouse counter finds a flat by tower and number, to charge its tab. */
    @GetMapping("/pos/flat")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','MANAGER','STAFF','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','BOOKINGS_ADMIN')")
    public ResponseEntity<CounterFlatDto> findFlat(
            @RequestParam long societyId,
            @RequestParam(required = false) String tower,
            @RequestParam String flat,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertSocietyAccess(principal, societyId);
        String towerBlock = tower == null ? "" : tower.trim();
        String flatNumber = flat.trim();
        return flatRepository.findByCommunityIdAndTowerBlockIgnoreCaseAndFlatNumberIgnoreCase(societyId, towerBlock, flatNumber)
                .map(f -> ResponseEntity.ok(new CounterFlatDto(f.getId(), f.getTowerBlock(), f.getFlatNumber(),
                        (f.getTowerBlock() == null || f.getTowerBlock().isBlank() ? "" : f.getTowerBlock() + "-") + f.getFlatNumber())))
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException(
                        "No flat " + (towerBlock.isEmpty() ? "" : towerBlock + "-") + flatNumber + " in this society"));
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
