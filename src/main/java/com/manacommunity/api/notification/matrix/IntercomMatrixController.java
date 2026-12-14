package com.manacommunity.api.notification.matrix;

import com.manacommunity.api.notification.diagnostics.PushNotificationDiagnosticsService;
import com.manacommunity.api.notification.diagnostics.PushNotificationDiagnosticsService.BlackholeDiagnosticReport;
import com.manacommunity.api.notification.matrix.IntercomMatrixDtos.*;
import com.manacommunity.api.telephony.intercom.model.ForkedDeviceDto;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping("/api/notifications/matrix")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER')")
public class IntercomMatrixController {

    private final IntercomMatrixService matrixService;
    private final PushNotificationDiagnosticsService diagnosticsService;

    @PostMapping("/oem-wakeup")
    public ResponseEntity<OemWakeupEvaluationResult> evaluateOemWakeup(
            @RequestBody OemWakeupEvaluationRequest request) {
        return ResponseEntity.ok(matrixService.evaluateOemWakeup(request));
    }

    @PostMapping("/cascade-probe")
    public ResponseEntity<ChannelMatrixProbeResult> executeCascadeProbe(
            @RequestBody ChannelMatrixProbeRequest request) {
        return ResponseEntity.ok(matrixService.executeChannelCascadeProbe(request));
    }

    @GetMapping("/flat-devices")
    public ResponseEntity<List<ForkedDeviceDto>> listFlatDevices(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId,
            @RequestParam String flatNumber) {
        Long resolvedCommunityId = resolveCommunityScope(principal, communityId);
        return ResponseEntity.ok(matrixService.resolveFlatDevices(resolvedCommunityId, flatNumber));
    }

    @PostMapping("/family-race")
    public ResponseEntity<FamilyResolutionRaceResult> executeFamilyRace(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody FamilyResolutionRaceRequest request) {
        if (principal != null) {
            request.setCommunityId(resolveCommunityScope(principal, request.getCommunityId()));
        }
        return ResponseEntity.ok(matrixService.executeConcurrentFamilyRace(request));
    }

    @GetMapping("/health")
    public ResponseEntity<BlackholeDiagnosticReport> getPipelineHealth() {
        return ResponseEntity.ok(diagnosticsService.evaluatePipelineHealth());
    }

    private static Long resolveCommunityScope(UserPrincipal principal, Long requestedCommunityId) {
        if (principal == null) {
            return requestedCommunityId;
        }
        Long callerCommunityId = principal.getCommunityId();
        boolean isSuperAdmin = principal.getUser() != null && principal.getUser().hasRole("SUPER_ADMIN");
        if (requestedCommunityId == null) {
            return callerCommunityId;
        }
        if (!isSuperAdmin && callerCommunityId != null && !Objects.equals(callerCommunityId, requestedCommunityId)) {
            throw new AccessDeniedException("Cannot inspect devices or run intercom diagnostics across communities");
        }
        return requestedCommunityId;
    }
}
