package com.manacommunity.api.healthguard.controller;

import com.manacommunity.api.healthguard.dto.*;
import com.manacommunity.api.healthguard.service.WearableProviderSyncService;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/healthguard/wearables/providers")
public class WearableSyncController {

    private final WearableProviderSyncService syncService;

    public WearableSyncController(WearableProviderSyncService syncService) {
        this.syncService = syncService;
    }

    @GetMapping
    public ResponseEntity<List<HealthProviderStatusDto>> getProviderStatuses(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(syncService.getProviderStatuses(principal.getId()));
    }

    @PostMapping("/{provider}/connect-url")
    public ResponseEntity<ProviderConnectUrlResponse> createAuthorizationUrl(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String provider,
            @Valid @RequestBody ProviderConnectUrlRequest request) {
        return ResponseEntity.ok(syncService.createAuthorizationUrl(principal.getId(), provider, request.getRedirectUri()));
    }

    @PostMapping("/{provider}/oauth-callback")
    public ResponseEntity<HealthProviderStatusDto> completeOAuthCallback(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String provider,
            @Valid @RequestBody ProviderOAuthCallbackRequest request) {
        return ResponseEntity.ok(syncService.completeOAuthCallback(
                principal.getId(), provider, request.getCode(), request.getState(), request.getRedirectUri()));
    }

    @PostMapping("/{provider}/sync")
    public ResponseEntity<ProviderSyncResponse> syncProvider(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String provider) {
        return ResponseEntity.ok(syncService.syncProvider(principal.getId(), provider));
    }

    @DeleteMapping("/{provider}")
    public ResponseEntity<Void> disconnectProvider(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String provider) {
        syncService.disconnectProvider(principal.getId(), provider);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/fitbit/webhook")
    public ResponseEntity<Void> verifyFitbitWebhook(@RequestParam(required = false) String verify) {
        return syncService.verifyFitbitChallenge(verify)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @PostMapping("/fitbit/webhook")
    public ResponseEntity<Map<String, Integer>> receiveFitbitWebhook(
            @RequestHeader(value = "X-Fitbit-Signature", required = false) String signature,
            @RequestBody(required = false) String rawBody) {
        int synced = syncService.handleFitbitWebhook(signature, rawBody);
        return ResponseEntity.ok(Map.of("syncedUsers", synced));
    }
}
