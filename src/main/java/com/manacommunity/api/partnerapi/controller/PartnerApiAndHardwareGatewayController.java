package com.manacommunity.api.partnerapi.controller;

import com.manacommunity.api.partnerapi.entity.DeprecatedApiTelemetry;
import com.manacommunity.api.partnerapi.entity.PartnerWebhookKey;
import com.manacommunity.api.partnerapi.service.HardwareSyncGatewayService;
import com.manacommunity.api.partnerapi.service.HardwareSyncGatewayService.*;
import com.manacommunity.api.partnerapi.service.PartnerHmacKeyRotationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class PartnerApiAndHardwareGatewayController {

    private final PartnerHmacKeyRotationService hmacService;
    private final HardwareSyncGatewayService hardwareGatewayService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.partnerapi.service.PartnerApiGovernanceService governanceService;

    // ── Dual-Key HMAC Signing, Scopes, Quotas & Sandbox ──────────────────────

    @GetMapping("/api/v1/partners/keys")
    public ResponseEntity<List<PartnerWebhookKey>> listKeys(@RequestParam(required = false) String partnerId) {
        return ResponseEntity.ok(hmacService.listKeys(partnerId));
    }

    @GetMapping("/api/v1/partners/keys/{partnerId}/quota")
    public ResponseEntity<?> getPartnerQuota(@PathVariable String partnerId) {
        if (governanceService == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(governanceService.getDailyQuotaStatus(partnerId));
    }

    @PostMapping("/api/v1/partners/sandbox/simulate")
    public ResponseEntity<?> simulateSandboxWebhook(@RequestBody Map<String, Object> body) {
        if (governanceService == null) return ResponseEntity.notFound().build();
        String partnerId = body.containsKey("partnerId") ? body.get("partnerId").toString() : null;
        String keyId = body.containsKey("keyId") ? body.get("keyId").toString() : null;
        String method = body.getOrDefault("method", "POST").toString();
        String path = body.getOrDefault("path", "/api/v1/partners/delivery/notify").toString();
        String rawBody = body.getOrDefault("payload", "{}").toString();
        return ResponseEntity.ok(governanceService.simulateSandboxWebhook(partnerId, keyId, method, path, rawBody));
    }

    @PostMapping("/api/v1/partners/keys/rotate")
    public ResponseEntity<PartnerWebhookKey> rotateKey(@RequestBody Map<String, Object> body) {
        String partnerId = body.get("partnerId").toString();
        int graceHours = body.containsKey("graceHours") ? Integer.parseInt(body.get("graceHours").toString()) : 168;
        if (body.containsKey("scopes") || body.containsKey("dailyQuota") || body.containsKey("environment")) {
            String scopes = body.getOrDefault("scopes", "delivery:write,hardware:sync").toString();
            Integer dailyQuota = body.containsKey("dailyQuota") ? Integer.valueOf(body.get("dailyQuota").toString()) : 10000;
            Integer rateLimit = body.containsKey("rateLimitPerSec") ? Integer.valueOf(body.get("rateLimitPerSec").toString()) : 60;
            String env = body.getOrDefault("environment", "LIVE").toString();
            String allowedCommunities = body.containsKey("allowedCommunityIds") && body.get("allowedCommunityIds") != null
                    ? body.get("allowedCommunityIds").toString() : null;
            return ResponseEntity.ok(hmacService.issueOrRotateKey(
                    partnerId, graceHours, scopes, dailyQuota, rateLimit, env, allowedCommunities, null));
        }
        return ResponseEntity.ok(hmacService.issueOrRotateKey(partnerId, graceHours));
    }

    @PostMapping("/api/v1/partners/keys/{keyId}/revoke")
    public ResponseEntity<PartnerWebhookKey> revokeKey(
            @PathVariable String keyId,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : null;
        return ResponseEntity.ok(hmacService.revokeKeyImmediately(keyId, reason));
    }

    @PostMapping("/api/v1/partners/keys/verify")
    public ResponseEntity<PartnerHmacKeyRotationService.VerificationResult> verifyWebhook(
            @RequestBody String rawPayload,
            @RequestHeader(value = "X-Partner-ID", required = false) String partnerId,
            @RequestHeader(value = "X-Key-ID", required = false) String keyId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        var result = hmacService.verifyCanonicalRequest(
                partnerId, keyId, "POST", "/api/v1/partners/keys/verify",
                timestamp, nonce, rawPayload, signature, Instant.now());
        HttpStatus status = result.valid() ? HttpStatus.OK
                : ("REPLAY_DETECTED".equals(result.statusCode()) ? HttpStatus.CONFLICT : HttpStatus.UNAUTHORIZED);
        return ResponseEntity.status(status).body(result);
    }

    // ── Hardware API Versioning & RFC 8594 Sunset Gateway ─────────────────────

    @PostMapping("/api/v2/hardware/sync")
    public ResponseEntity<V2HardwareSyncResponse> syncHardwareV2(
            @RequestBody V2HardwareSyncRequest req,
            @RequestHeader(value = "X-Partner-ID", required = false) String partnerId,
            @RequestHeader(value = "X-Key-ID", required = false) String keyId,
            @RequestHeader(value = "X-Sandbox-Mode", required = false) String sandboxMode) {
        if (governanceService != null && (keyId != null || partnerId != null)) {
            governanceService.authorizeAndMeter(
                    partnerId, keyId, "hardware:sync", req.communityId(), "true".equalsIgnoreCase(sandboxMode));
        }
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-API-Version", "2.0");
        return ResponseEntity.ok().headers(headers).body(hardwareGatewayService.syncV2(req));
    }

    @PostMapping("/api/v1/hardware/sync")
    public ResponseEntity<?> syncHardwareV1(
            @RequestBody V1HardwareSyncRequest req,
            @RequestHeader(value = "X-Partner-ID", required = false) String partnerId,
            @RequestHeader(value = "X-Key-ID", required = false) String keyId,
            @RequestHeader(value = "X-Sandbox-Mode", required = false) String sandboxMode) {
        if (governanceService != null && (keyId != null || partnerId != null)) {
            governanceService.authorizeAndMeter(
                    partnerId, keyId, "hardware:sync", req.community_id(), "true".equalsIgnoreCase(sandboxMode));
        }
        HttpHeaders headers = new HttpHeaders();
        headers.add("Deprecation", "true");
        headers.add("Sunset", HardwareSyncGatewayService.V1_SUNSET_HTTP_DATE);
        headers.add("Link", HardwareSyncGatewayService.V2_SUCCESSOR_LINK);
        headers.add("X-API-Version", "1.0");
        try {
            return ResponseEntity.ok().headers(headers).body(hardwareGatewayService.syncV1Compat(req));
        } catch (DeprecatedEndpointSunsetException ex) {
            return ResponseEntity.status(HttpStatus.GONE).headers(headers)
                    .body(Map.of("error", "GONE", "message", ex.getMessage()));
        }
    }

    @GetMapping("/api/v1/partners/deprecation/laggards")
    public ResponseEntity<List<DeprecatedApiTelemetry>> getLaggards() {
        return ResponseEntity.ok(hardwareGatewayService.getDeprecatedLaggards());
    }

    @PutMapping("/api/v1/partners/deprecation/v1-sunset")
    public ResponseEntity<Map<String, Object>> toggleV1Sunset(@RequestBody Map<String, Object> body) {
        boolean enabled = Boolean.parseBoolean(body.getOrDefault("enabled", "false").toString());
        hardwareGatewayService.setV1SunsetEnabled(enabled);
        return ResponseEntity.ok(Map.of("v1SunsetEnabled", hardwareGatewayService.isV1SunsetEnabled()));
    }
}
