package com.manacommunity.api.telephony.exotel.controller;

import com.manacommunity.api.telephony.exotel.entity.ExotelCallSession;
import com.manacommunity.api.telephony.exotel.service.ExotelTelephonyService;
import com.manacommunity.api.user.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/integrations/exotel")
@RequiredArgsConstructor
@Tag(name = "Exotel Telephony Integration", description = "Click-to-call masking, gate IVR bridge, and Exotel callback ingestion")
public class ExotelWebhookController {

    private final ExotelTelephonyService exotelService;

    @PostMapping("/calls/connect")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Initiate masked Exotel IVR bridge call with circuit-broken failover")
    public ResponseEntity<ExotelCallSession> initiateCall(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        Long requestedCommunityId = body.containsKey("communityId") && body.get("communityId") != null
                ? Long.valueOf(body.get("communityId").toString()) : null;
        Long communityId = resolveAuthorizedCommunityId(principal, requestedCommunityId);
        Long flatId = body.containsKey("flatId") && body.get("flatId") != null
                ? Long.valueOf(body.get("flatId").toString()) : null;
        String from = String.valueOf(body.getOrDefault("fromNumber", ""));
        String to = String.valueOf(body.getOrDefault("toNumber", ""));
        String virtualNum = body.containsKey("virtualNumber") && body.get("virtualNumber") != null
                ? body.get("virtualNumber").toString() : null;
        return ResponseEntity.ok(exotelService.initiateMaskedBridgeCall(communityId, flatId, from, to, virtualNum));
    }

    @PostMapping("/webhook/status")
    @Operation(summary = "Receive Exotel passthru/status callback idempotently by CallSid")
    public ResponseEntity<?> handleStatusCallback(
            @RequestHeader(value = "X-Exotel-Token", required = false) String token,
            @RequestParam Map<String, String> params,
            @RequestBody(required = false) String rawPayload) {
        if (!exotelService.verifyWebhookToken(token)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid X-Exotel-Token"));
        }
        return ResponseEntity.ok(exotelService.handleStatusCallback(params, rawPayload));
    }

    @GetMapping("/calls")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<ExotelCallSession>> listCalls(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long communityId) {
        Long authorizedCommunityId = resolveAuthorizedCommunityId(principal, communityId);
        return ResponseEntity.ok(exotelService.listCommunityCalls(authorizedCommunityId));
    }

    private Long resolveAuthorizedCommunityId(UserPrincipal principal, Long requestedCommunityId) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required");
        }
        boolean isSuperAdmin = principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        if (isSuperAdmin && requestedCommunityId != null) {
            return requestedCommunityId;
        }
        Long callerCommunityId = principal.getCommunityId();
        if (callerCommunityId == null) {
            throw new AccessDeniedException("Caller has no assigned community");
        }
        if (requestedCommunityId != null && !requestedCommunityId.equals(callerCommunityId)) {
            throw new AccessDeniedException("Access denied for this community");
        }
        return callerCommunityId;
    }
}
