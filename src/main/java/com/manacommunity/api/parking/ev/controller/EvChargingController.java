package com.manacommunity.api.parking.ev.controller;

import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.parking.ev.dto.*;
import com.manacommunity.api.parking.ev.service.EvChargingService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/parking/ev")
@RequiredArgsConstructor
public class EvChargingController {

    private final EvChargingService evChargingService;
    private final LoggedInUserService loggedInUserService;

    /**
     * IoT / OCPP Telemetry Heartbeat Webhook.
     */
    @PostMapping("/telemetry")
    public ResponseEntity<Void> recordTelemetry(@Valid @RequestBody EvTelemetryRequest request) {
        throw integrationUnavailable("EV telemetry requires a configured, authenticated charger webhook");
    }

    /**
     * Start EV Charging Session.
     */
    @PostMapping("/sessions/start")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EvChargingSessionResponse> startSession(
            @Valid @RequestBody StartChargingRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(evChargingService.startSession(loggedInUserService.resolve(principal), request));
    }

    /**
     * Stop EV Charging Session & Settle.
     */
    @PostMapping("/sessions/{sessionId}/stop")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EvChargingSessionResponse> stopSession(
            @PathVariable Long sessionId,
            @Valid @RequestBody StopChargingRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(evChargingService.stopSession(
                loggedInUserService.resolve(principal), sessionId, request));
    }

    /**
     * Get real-time status of all community EV chargers.
     */
    @GetMapping("/chargers")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<EvChargerResponse>> getChargers(@AuthenticationPrincipal UserPrincipal principal) {
        LoggedInUserService.ResolvedUser user = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(evChargingService.getChargers(user.communityId()));
    }

    /**
     * Get live telemetry snapshot for mobile app dashboard.
     */
    @GetMapping("/chargers/{chargerId}/live")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EvLiveTelemetryResponse> getLiveTelemetry(@PathVariable Long chargerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        LoggedInUserService.ResolvedUser user = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(evChargingService.getLiveTelemetry(chargerId, user.communityId()));
    }

    /**
     * Get resident's charging history.
     */
    @GetMapping("/sessions/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<EvChargingSessionResponse>> getMySessions(@AuthenticationPrincipal UserPrincipal principal) {
        LoggedInUserService.ResolvedUser user = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(evChargingService.getMySessions(user.user().getId()));
    }

    // ── Mobile-facing alias paths ─────────────────────────────────────────────
    // Mobile calls flat paths (/stations, /history, /start, /stop, /book,
    // /active-session) while the service uses /chargers and /sessions/*.

    @GetMapping("/stations")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<EvChargerResponse>> getStations(@AuthenticationPrincipal UserPrincipal principal) {
        LoggedInUserService.ResolvedUser user = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(evChargingService.getChargers(user.communityId()));
    }

    @GetMapping("/history")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<EvChargingSessionResponse>> getHistory(@AuthenticationPrincipal UserPrincipal principal) {
        LoggedInUserService.ResolvedUser user = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(evChargingService.getMySessions(user.user().getId()));
    }

    @PostMapping("/start")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EvChargingSessionResponse> startSessionFlat(
            @Valid @RequestBody StartChargingRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(evChargingService.startSession(loggedInUserService.resolve(principal), request));
    }

    @PostMapping("/stop")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<EvChargingSessionResponse> stopSessionFlat(
            @RequestParam Long sessionId,
            @Valid @RequestBody StopChargingRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(evChargingService.stopSession(
                loggedInUserService.resolve(principal), sessionId, request));
    }

    @PostMapping("/book")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> bookSlot(
            @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser resident = loggedInUserService.resolve(principal);
        Long chargerId = request != null && request.get("chargerId") != null
                ? Long.valueOf(String.valueOf(request.get("chargerId")))
                : null;
        String vehicleNumber = request != null && request.get("vehicleNumber") != null
                ? String.valueOf(request.get("vehicleNumber"))
                : null;
        java.time.LocalDate date = request != null && request.get("date") != null
                ? java.time.LocalDate.parse(String.valueOf(request.get("date")))
                : null;
        java.time.LocalTime startTime = request != null && request.get("startTime") != null
                ? java.time.LocalTime.parse(String.valueOf(request.get("startTime")))
                : null;
        Integer durationHours = request != null && request.get("durationHours") != null
                ? Integer.valueOf(String.valueOf(request.get("durationHours")))
                : 1;
        return ResponseEntity.status(HttpStatus.CREATED).body(
                evChargingService.bookChargerSlot(resident, chargerId, vehicleNumber, date, startTime, durationHours));
    }

    @GetMapping("/active-session")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> getActiveSession(@AuthenticationPrincipal UserPrincipal principal) {
        LoggedInUserService.ResolvedUser user = loggedInUserService.resolveContext(principal);
        return ResponseEntity.ok(evChargingService.getActiveSession(user.user().getId())
                .<Map<String, Object>>map(session -> Map.of("active", true, "session", session))
                .orElseGet(() -> Map.of("active", false)));
    }

    private static org.springframework.web.server.ResponseStatusException integrationUnavailable(String message) {
        return new org.springframework.web.server.ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }
}
