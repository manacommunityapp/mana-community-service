package com.manacommunity.api.telephony.intercom.controller;

import com.manacommunity.api.telephony.intercom.service.IntercomGatewayService;
import com.manacommunity.api.telephony.intercom.service.IntercomGatewayService.IntercomCallDto;
import com.manacommunity.api.telephony.intercom.service.IntercomGatewayService.IntercomDeviceDto;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST API matching the mobile/web {@code intercomService} contract at {@code /api/intercom/**}.
 */
@RestController
@RequestMapping("/api/intercom")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class IntercomController {

    private final IntercomGatewayService intercomService;
    private final LoggedInUserService loggedInUserService;

    @Data
    public static class InitiateCallRequest {
        private Long deviceId;
        @NotBlank
        private String flatNumber;
        @NotBlank
        private String callerName;
        private String callerPhone;
        private String visitorPassCode;
    }

    @Data
    public static class AnswerCallRequest {
        @NotNull
        private Long callId;
        @NotBlank
        private String action; // ANSWER | DECLINE
    }

    @Data
    public static class CallActionRequest {
        @NotNull
        private Long callId;
        @NotBlank
        private String action; // UNLOCK_GATE | DENY_ENTRY | END_CALL
        private String reason;
    }

    @GetMapping("/devices")
    public ResponseEntity<List<IntercomDeviceDto>> getDevices(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(intercomService.listDevices(caller));
    }

    @GetMapping("/calls/recent")
    public ResponseEntity<List<IntercomCallDto>> getRecentCalls(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "20") int limit) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(intercomService.listRecentCalls(caller, isGuardOrAdmin(principal), limit));
    }

    @GetMapping("/calls/active")
    public ResponseEntity<IntercomCallDto> getActiveCall(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(intercomService.getActiveCall(caller));
    }

    @PostMapping("/calls/initiate")
    @PreAuthorize("hasAuthority('Manage Gate')")
    public ResponseEntity<IntercomCallDto> initiateCall(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody InitiateCallRequest req) {
        AppUser guard = loggedInUserService.resolve(principal);
        IntercomCallDto created = intercomService.initiateCall(
                guard, req.getDeviceId(), req.getFlatNumber(),
                req.getCallerName(), req.getCallerPhone(), req.getVisitorPassCode());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/calls/answer")
    public ResponseEntity<IntercomCallDto> answerCall(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AnswerCallRequest req) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(
                intercomService.answerCall(caller, req.getCallId(), req.getAction(), isGuardOrAdmin(principal)));
    }

    @PostMapping("/calls/action")
    public ResponseEntity<Map<String, Object>> performCallAction(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CallActionRequest req) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(
                intercomService.performCallAction(caller, req.getCallId(), req.getAction(), req.getReason(),
                        isGuardOrAdmin(principal)));
    }

    @PostMapping("/devices/{deviceId}/unlock")
    public ResponseEntity<Map<String, Object>> unlockGateRemote(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long deviceId) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(intercomService.unlockGateRemote(caller, deviceId));
    }

    private static boolean isGuardOrAdmin(UserPrincipal principal) {
        if (principal == null || principal.getAuthorities() == null) return false;
        return principal.getAuthorities().stream().anyMatch(a ->
                "Manage Gate".equals(a.getAuthority())
                        || "View Admin".equals(a.getAuthority())
                        || "ROLE_ADMIN".equals(a.getAuthority())
                        || "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }
}
