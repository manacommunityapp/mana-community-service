package com.manacommunity.api.sync;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.sync.dto.SyncDtos.*;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/sync")
@RequiredArgsConstructor
public class OfflineSyncController {

    /** Guards are left out on purpose: they work at a gate but do not decide which one a tablet is. */
    private static final String CAN_MANAGE_TABLETS =
            "hasAuthority('Manage Guards') or hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN',"
                    + "'ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','VISITORS_ADMIN')";

    private final OfflineSyncService syncService;
    private final GateTabletService gateTabletService;

    @PostMapping("/push")
    public ResponseEntity<PushSyncBatchResult> pushOfflineBatch(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody PushSyncBatchRequest request) {
        return ResponseEntity.ok(syncService.processPushSync(SyncCaller.bind(request, principal)));
    }

    @PostMapping("/pull")
    public ResponseEntity<PullSyncResponse> pullDelta(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody PullSyncRequest request) {
        return ResponseEntity.ok(syncService.processPullSync(SyncCaller.bind(request, principal)));
    }

    @PostMapping("/gate/register")
    @PreAuthorize("hasAuthority('Manage Gate') or hasRole('ADMIN')")
    public ResponseEntity<SignedGateRosterBundle> registerGateDevice(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody GateDeviceRegisterRequest request) {
        return ResponseEntity.ok(syncService.registerGateDeviceAndRoster(principal.getCommunityId(), request));
    }

    @GetMapping("/gate/roster")
    @PreAuthorize("hasAuthority('Manage Gate') or hasRole('ADMIN')")
    public ResponseEntity<SignedGateRosterBundle> fetchGateRoster(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam String deviceId) {
        return ResponseEntity.ok(syncService.getGateRoster(principal.getCommunityId(), deviceId));
    }

    @GetMapping("/gate/tablets")
    @PreAuthorize(CAN_MANAGE_TABLETS)
    public ResponseEntity<List<GateTabletDto>> listGateTablets(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(gateTabletService.list(ErpTenantGuard.requireCommunityId(principal)));
    }

    @PutMapping("/gate/tablets/{deviceId}/blocked")
    @PreAuthorize(CAN_MANAGE_TABLETS)
    public ResponseEntity<GateTabletDto> setTabletBlocked(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String deviceId,
            @Valid @RequestBody GateBlockRequest request) {
        return ResponseEntity.ok(gateTabletService.setBlocked(
                ErpTenantGuard.requireCommunityId(principal), deviceId, request.getBlocked(), principal.getUserId()));
    }

    @PutMapping("/gate/tablets/{deviceId}/gate")
    @PreAuthorize(CAN_MANAGE_TABLETS)
    public ResponseEntity<GateTabletDto> assignGate(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String deviceId,
            @Valid @RequestBody GateAssignmentRequest request) {
        return ResponseEntity.ok(gateTabletService.assignGate(
                ErpTenantGuard.requireCommunityId(principal), deviceId, request.getGateName(), principal.getUserId()));
    }

    /** Guards are left out, so nobody can wave through a problem with their own entry. */
    @GetMapping("/gate/anomalies")
    @PreAuthorize(CAN_MANAGE_TABLETS)
    public ResponseEntity<List<GateAnomalyDto>> listGateAnomalies(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(syncService.getUnresolvedGateAnomalies(ErpTenantGuard.requireCommunityId(principal)));
    }

    /** Records what really happened at the gate for a refused offline visitor entry, then marks it reviewed. */
    @PostMapping("/gate/anomalies/{auditId}/record")
    @PreAuthorize(CAN_MANAGE_TABLETS)
    public ResponseEntity<GateAnomalyDto> recordAnomaly(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long auditId,
            @RequestBody(required = false) Map<String, String> body) {
        String note = body != null ? body.get("note") : null;
        return ResponseEntity.ok(syncService.recordGateAnomaly(
                ErpTenantGuard.requireCommunityId(principal), auditId, principal.getUserId(), note));
    }

    @PostMapping("/gate/anomalies/{auditId}/resolve")
    @PreAuthorize(CAN_MANAGE_TABLETS)
    public ResponseEntity<GateAnomalyDto> resolveAnomaly(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long auditId,
            @RequestBody(required = false) Map<String, String> body) {
        String note = body != null ? body.get("note") : null;
        return ResponseEntity.ok(syncService.resolveGateAnomaly(
                ErpTenantGuard.requireCommunityId(principal), auditId, principal.getUserId(), note));
    }
}
