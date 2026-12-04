package com.manacommunity.api.devices.controller;

import com.manacommunity.api.devices.dto.SmartDeviceDtos.*;
import com.manacommunity.api.devices.service.SmartDeviceService;
import com.manacommunity.api.platform.web.ApiResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/devices", "/api/smart-devices", "/api/v1/smart-devices"})
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class SmartDeviceController {

    private final SmartDeviceService deviceService;
    private final LoggedInUserService loggedInUserService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.devices.service.OfflineSmartLockPinService offlineSmartLockPinService;

    // ── Registry ──────────────────────────────────────────────────────────

    @GetMapping({"", "/my"})
    public ResponseEntity<ApiResponse<List<DeviceResponse>>> listDevices(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String type) {
        if (principal == null) {
            throw new org.springframework.security.access.AccessDeniedException("Authentication required");
        }
        Long communityId = principal.getCommunityId();
        return ResponseEntity.ok(ApiResponse.ok(deviceService.getDevices(communityId, type)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<DeviceResponse>> getDevice(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        DeviceResponse device = assertDeviceInCallerCommunity(id, principal);
        return ResponseEntity.ok(ApiResponse.ok(device));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<DeviceResponse>> registerDevice(
            @Valid @RequestBody RegisterDeviceRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = assertFmOrAdmin(principal);
        assertSameCommunity(caller, req.communityId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(deviceService.registerDevice(req)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<DeviceResponse>> updateDevice(
            @PathVariable Long id,
            @Valid @RequestBody RegisterDeviceRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = assertFmOrAdmin(principal);
        assertDeviceInCallerCommunity(id, principal);
        assertSameCommunity(caller, req.communityId());
        return ResponseEntity.ok(ApiResponse.ok(deviceService.updateDevice(id, req)));
    }

    // ── Control ───────────────────────────────────────────────────────────

    @PostMapping("/{id}/control")
    public ResponseEntity<ApiResponse<DeviceControlResult>> controlDevice(
            @PathVariable Long id,
            @Valid @RequestBody ControlDeviceRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertDeviceInCallerCommunity(id, principal);
        AppUser user = loggedInUserService.resolve(principal);
        String role = user.getRole() != null ? user.getRole() : "RESIDENT";
        DeviceControlResult result = deviceService.controlDevice(
                id, req.action(), user.getId(), role, req.requestSource());
        if ("DENIED".equals(result.result())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error(result.errorMessage()));
        }
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    // ── Logs ──────────────────────────────────────────────────────────────

    @GetMapping("/{id}/log")
    public ResponseEntity<ApiResponse<Page<DeviceControlLogResponse>>> getLog(
            @PathVariable Long id,
            @PageableDefault(size = 20) Pageable pageable,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertDeviceInCallerCommunity(id, principal);
        return ResponseEntity.ok(ApiResponse.ok(deviceService.getControlLog(id, pageable)));
    }

    @GetMapping("/my-actions")
    public ResponseEntity<ApiResponse<Page<DeviceControlLogResponse>>> myActions(
            @AuthenticationPrincipal UserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(ApiResponse.ok(deviceService.getMyActions(user.getId(), pageable)));
    }

    // ── Heartbeat ─────────────────────────────────────────────────────────

    @PostMapping("/{id}/heartbeat")
    public ResponseEntity<ApiResponse<Map<String, String>>> heartbeat(@PathVariable Long id) {
        deviceService.updateHeartbeat(id);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("status", "ok")));
    }

    // ── Visitor OTP ───────────────────────────────────────────────────────

    @PostMapping("/{id}/visitor-otp")
    public ResponseEntity<ApiResponse<OtpResponse>> issueOtp(
            @PathVariable Long id,
            @Valid @RequestBody IssueOtpRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertDeviceInCallerCommunity(id, principal);
        AppUser user = loggedInUserService.resolve(principal);
        int minutes = req.validMinutes() > 0 ? req.validMinutes() : 60;
        OtpResponse otp = deviceService.issueVisitorOtp(id, user.getId(), req.visitorName(), minutes);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(otp));
    }

    @PostMapping("/{id}/verify-otp")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> verifyOtp(
            @PathVariable Long id,
            @Valid @RequestBody VerifyOtpRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        assertDeviceInCallerCommunity(id, principal);
        boolean valid = deviceService.verifyAndUseOtp(id, req.otp());
        return ResponseEntity.ok(ApiResponse.ok(Map.of("valid", valid)));
    }

    @DeleteMapping("/otps/{otpId}")
    public ResponseEntity<ApiResponse<Map<String, String>>> revokeOtp(
            @PathVariable Long otpId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        deviceService.revokeOtp(otpId, user.getId());
        return ResponseEntity.ok(ApiResponse.ok(Map.of("status", "revoked")));
    }

    @PostMapping("/{id}/offline-pin")
    public ResponseEntity<ApiResponse<com.manacommunity.api.devices.service.OfflineSmartLockPinService.OfflinePinDescriptor>> generateOfflinePin(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (offlineSmartLockPinService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ApiResponse.error("Offline PIN service unavailable"));
        }
        assertDeviceInCallerCommunity(id, principal);
        AppUser user = loggedInUserService.resolve(principal);
        String visitorName = body.getOrDefault("visitorName", "Visitor").toString();
        java.time.Instant validFrom = body.containsKey("validFrom")
                ? java.time.Instant.parse(body.get("validFrom").toString())
                : java.time.Instant.now();
        java.time.Instant validUntil = body.containsKey("validUntil")
                ? java.time.Instant.parse(body.get("validUntil").toString())
                : validFrom.plusSeconds(7200);
        boolean singleUse = !body.containsKey("singleUse") || Boolean.parseBoolean(body.get("singleUse").toString());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(
                offlineSmartLockPinService.generateTimeBoundPin(id, user.getId(), visitorName, validFrom, validUntil, singleUse)
        ));
    }

    @PostMapping("/{id}/verify-offline-pin")
    public ResponseEntity<ApiResponse<com.manacommunity.api.devices.service.OfflineSmartLockPinService.OfflineVerificationResult>> verifyOfflinePin(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (offlineSmartLockPinService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ApiResponse.error("Offline PIN service unavailable"));
        }
        assertDeviceInCallerCommunity(id, principal);
        String masterSecretHex = body.get("masterSecretHex").toString();
        String pinCode = body.get("pinCode").toString();
        java.time.Instant checkTime = body.containsKey("checkTime")
                ? java.time.Instant.parse(body.get("checkTime").toString())
                : java.time.Instant.now();
        return ResponseEntity.ok(ApiResponse.ok(
                offlineSmartLockPinService.verifyOnOfflineLockFirmware(masterSecretHex, id, pinCode, checkTime, null)
        ));
    }

    // ── Helper ────────────────────────────────────────────────────────────

    private void assertDeviceCommunityAccess(Long deviceId, UserPrincipal principal) {
        assertDeviceInCallerCommunity(deviceId, principal);
    }

    private AppUser assertFmOrAdmin(UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String role = user.getRole();
        if (!"FM".equals(role) && !"ADMIN".equals(role) && !"SUPER_ADMIN".equals(role)) {
            throw new AccessDeniedException("Only FM or ADMIN may manage devices");
        }
        return user;
    }

    private DeviceResponse assertDeviceInCallerCommunity(Long deviceId, UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        DeviceResponse device = deviceService.getDevice(deviceId);
        Long targetCommunityId = device.communityId();
        if ("SUPER_ADMIN".equals(caller.getRole()) || targetCommunityId == null) {
            return device;
        }
        Long callerCid = (principal != null && principal.getCommunityId() != null)
                ? principal.getCommunityId()
                : (caller.getCommunity() != null ? caller.getCommunity().getId() : null);
        if (callerCid == null || !callerCid.equals(targetCommunityId)) {
            throw new AccessDeniedException("Cross-community smart device access denied");
        }
        return device;
    }

    private void assertSameCommunity(AppUser caller, Long targetCommunityId) {
        if ("SUPER_ADMIN".equals(caller.getRole()) || targetCommunityId == null) {
            return;
        }
        Long callerCid = caller.getCommunity() != null ? caller.getCommunity().getId() : null;
        if (callerCid == null || !callerCid.equals(targetCommunityId)) {
            throw new AccessDeniedException("Cross-community smart device access denied");
        }
    }
}
