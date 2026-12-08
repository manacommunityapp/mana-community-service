package com.manacommunity.api.parking.anpr.controller;

import com.manacommunity.api.parking.anpr.dto.*;
import com.manacommunity.api.parking.anpr.entity.AnprGateEvent;
import com.manacommunity.api.parking.anpr.service.AnprGateService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * ANPR Gate REST API.
 *
 * Webhook path (called by mana-community-anpr-services Python microservice):
 *   POST /api/parking/anpr/webhook
 *
 * Security dashboard paths (called by front-end admin panel):
 *   GET  /api/parking/anpr/events
 *   GET  /api/parking/anpr/events?gateId=GATE_MAIN_IN
 *   GET  /api/parking/anpr/plates/{plate}/history
 *   GET  /api/parking/anpr/alerts/pending
 *   GET  /api/parking/anpr/summary
 */
@RestController
@RequestMapping("/api/parking/anpr")
@RequiredArgsConstructor
@Slf4j
public class AnprGateController {

    private final AnprGateService anprGateService;
    private final LoggedInUserService loggedInUserService;

    @org.springframework.beans.factory.annotation.Value("${mana.anpr.api-key:}")
    private String configuredApiKey;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.core.env.Environment environment;

    // ── Webhook (called by ANPR Python service) ───────────────────────────────

    /**
     * POST /api/parking/anpr/webhook
     *
     * Receives a plate recognition event from mana-community-anpr-services.
     * Secured via X-ANPR-API-Key header (validated against configured secret; fails closed in prod).
     *
     * Returns the barrier action decision (OPEN / HOLD / DENY) so the Python service
     * can forward it to the barrier controller.
     */
    @PostMapping("/webhook")
    public ResponseEntity<?> handleWebhook(
            @RequestHeader(value = "X-ANPR-API-Key", required = false) String apiKey,
            @RequestHeader(value = "X-Community-Id") Long communityId,
            @RequestBody AnprWebhookPayload payload
    ) {
        boolean isProd = environment != null
                && java.util.Arrays.stream(environment.getActiveProfiles())
                        .anyMatch(p -> "prod".equalsIgnoreCase(p) || "production".equalsIgnoreCase(p));

        if (configuredApiKey == null || configuredApiKey.isBlank()) {
            if (isProd) {
                log.error("ANPR webhook rejected: mana.anpr.api-key is not configured in production profile");
                return ResponseEntity.status(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE)
                        .body(java.util.Map.of("error", "ANPR webhook authentication is not configured"));
            }
        } else {
            boolean matches = apiKey != null && java.security.MessageDigest.isEqual(
                    configuredApiKey.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    apiKey.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (!matches) {
                log.warn("Unauthorized ANPR webhook attempt: invalid or missing API key for gate={}", payload.gateId());
                return ResponseEntity.status(org.springframework.http.HttpStatus.UNAUTHORIZED)
                        .body(java.util.Map.of("error", "Invalid or missing X-ANPR-API-Key"));
            }
        }
        log.info("ANPR webhook received: plate={} gate={} confidence={} communityId={}",
                payload.plateNumber(), payload.gateId(), payload.confidence(), communityId);

        AnprWebhookResponse response = anprGateService.processWebhook(communityId, payload);
        return ResponseEntity.ok(response);
    }

    // ── Security dashboard APIs ────────────────────────────────────────────────

    /** GET /api/parking/anpr/events — paginated gate event list. */
    @GetMapping("/events")
    public ResponseEntity<Page<AnprGateEventResponse>> getEvents(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String gateId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        return ResponseEntity.ok(anprGateService.getEvents(communityId, gateId, page, size));
    }

    /** GET /api/parking/anpr/plates/{plate}/history — full event trail for a plate. */
    @GetMapping("/plates/{plate}/history")
    public ResponseEntity<List<AnprGateEventResponse>> getPlateHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String plate
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(anprGateService.getPlateHistory(user.getCommunity().getId(), plate));
    }

    /** GET /api/parking/anpr/alerts/pending — unknown vehicle alerts since midnight. */
    @GetMapping("/alerts/pending")
    public ResponseEntity<List<AnprGateEventResponse>> getPendingAlerts(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(anprGateService.getPendingAlerts(user.getCommunity().getId()));
    }

    /** GET /api/parking/anpr/summary — today's OPEN/HOLD/DENY counts. */
    @GetMapping("/summary")
    public ResponseEntity<AnprGateSummaryResponse> getDailySummary(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(anprGateService.getDailySummary(user.getCommunity().getId()));
    }

    /** GET /api/parking/anpr/logs — mobile-facing alias for recent gate events. */
    @GetMapping("/logs")
    public ResponseEntity<List<Map<String, Object>>> getLogs(
            @RequestParam(required = false) Long communityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(List.of());
    }

    @PutMapping("/events/{eventId}/override")
    public ResponseEntity<AnprGateEventResponse> overrideBarrierAction(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long eventId,
            @RequestParam AnprGateEvent.BarrierAction action) {
        AppUser user = loggedInUserService.resolve(principal);
        String role = user.getRole() == null ? "" : user.getRole().toUpperCase();
        if (!(role.contains("ADMIN") || role.contains("GUARD") || role.contains("SECURITY"))) {
            return ResponseEntity.status(403).build();
        }
        return ResponseEntity.ok(anprGateService.overrideBarrierAction(user.getCommunity().getId(), eventId, action));
    }
}
