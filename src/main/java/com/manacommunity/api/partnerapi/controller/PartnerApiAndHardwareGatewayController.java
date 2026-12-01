package com.manacommunity.api.partnerapi.controller;

import com.manacommunity.api.partnerapi.entity.DeprecatedApiTelemetry;
import com.manacommunity.api.partnerapi.entity.PartnerWebhookKey;
import com.manacommunity.api.partnerapi.service.HardwareSyncGatewayService;
import com.manacommunity.api.partnerapi.service.HardwareSyncGatewayService.*;
import com.manacommunity.api.partnerapi.service.PartnerHmacKeyRotationService;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequiredArgsConstructor
public class PartnerApiAndHardwareGatewayController {

    public record SandboxSimulationRequest(
            @Size(max = 64) String partnerId,
            @Size(max = 64) String keyId,
            @Pattern(regexp = "[A-Za-z]{3,10}") String method,
            @Size(max = 2048) String path,
            @Size(max = 1_000_000) String payload) {}

    public record PartnerKeyRotationRequest(
            @NotBlank @Size(max = 64) String partnerId,
            @Min(1) @Max(8760) Integer graceHours,
            @Size(max = 500) String scopes,
            @Min(1) Integer dailyQuota,
            @Min(1) Integer rateLimitPerSec,
            @Pattern(regexp = "(?i)LIVE|SANDBOX") String environment,
            @Size(max = 500) String allowedCommunityIds) {}

    public record PartnerKeyRevokeRequest(@Size(max = 255) String reason) {}

    public record V1SunsetRequest(@NotNull Boolean enabled) {}

    private final PartnerHmacKeyRotationService hmacService;
    private final HardwareSyncGatewayService hardwareGatewayService;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.partnerapi.service.PartnerApiGovernanceService governanceService;

    // ── Dual-Key HMAC Signing, Scopes, Quotas & Sandbox ──────────────────────

    @GetMapping("/api/v1/partners/keys")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<List<PartnerWebhookKey>> listKeys(@RequestParam(required = false) String partnerId) {
        return ResponseEntity.ok(hmacService.listKeys(partnerId));
    }

    @GetMapping("/api/v1/partners/keys/{partnerId}/quota")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<?> getPartnerQuota(@PathVariable String partnerId) {
        if (governanceService == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(governanceService.getDailyQuotaStatus(partnerId));
    }

    @PostMapping("/api/v1/partners/sandbox/simulate")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<?> simulateSandboxWebhook(@Valid @RequestBody SandboxSimulationRequest body) {
        if (governanceService == null) return ResponseEntity.notFound().build();
        String method = body.method() != null ? body.method() : "POST";
        String path = body.path() != null ? body.path() : "/api/v1/partners/delivery/notify";
        String rawBody = body.payload() != null ? body.payload() : "{}";
        return ResponseEntity.ok(governanceService.simulateSandboxWebhook(
                body.partnerId(), body.keyId(), method, path, rawBody));
    }

    @PostMapping("/api/v1/partners/keys/rotate")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<PartnerWebhookKey> rotateKey(@Valid @RequestBody PartnerKeyRotationRequest body) {
        String partnerId = body.partnerId();
        int graceHours = body.graceHours() != null ? body.graceHours() : 168;
        if (body.scopes() != null || body.dailyQuota() != null || body.rateLimitPerSec() != null
                || body.environment() != null || body.allowedCommunityIds() != null) {
            String scopes = body.scopes() != null ? body.scopes() : "delivery:write,hardware:sync";
            Integer dailyQuota = body.dailyQuota() != null ? body.dailyQuota() : 10000;
            Integer rateLimit = body.rateLimitPerSec() != null ? body.rateLimitPerSec() : 60;
            String env = body.environment() != null ? body.environment() : "LIVE";
            String allowedCommunities = body.allowedCommunityIds();
            return ResponseEntity.ok(hmacService.issueOrRotateKey(
                    partnerId, graceHours, scopes, dailyQuota, rateLimit, env, allowedCommunities, null));
        }
        return ResponseEntity.ok(hmacService.issueOrRotateKey(partnerId, graceHours));
    }

    @PostMapping("/api/v1/partners/keys/{keyId}/revoke")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<PartnerWebhookKey> revokeKey(
            @PathVariable String keyId,
            @Valid @RequestBody(required = false) PartnerKeyRevokeRequest body) {
        String reason = body != null ? body.reason() : null;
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
            @RequestBody String rawBody,
            @RequestHeader(value = "X-Partner-ID", required = false) String partnerId,
            @RequestHeader(value = "X-Key-ID", required = false) String keyId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestHeader(value = "X-Sandbox-Mode", required = false) String sandboxMode) {
        V2HardwareSyncRequest req = parseAndValidate(rawBody, V2HardwareSyncRequest.class);
        authorizeHardwareRequest(partnerId, keyId, timestamp, nonce, signature,
                HardwareSyncGatewayService.V2_ENDPOINT,
                rawBody, req.communityId(), sandboxMode);
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-API-Version", "2.0");
        return ResponseEntity.ok().headers(headers).body(hardwareGatewayService.syncV2(req));
    }

    @PostMapping("/api/v1/hardware/sync")
    public ResponseEntity<?> syncHardwareV1(
            @RequestBody String rawBody,
            @RequestHeader(value = "X-Partner-ID", required = false) String partnerId,
            @RequestHeader(value = "X-Key-ID", required = false) String keyId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestHeader(value = "X-Sandbox-Mode", required = false) String sandboxMode) {
        V1HardwareSyncRequest req = parseAndValidate(rawBody, V1HardwareSyncRequest.class);
        authorizeHardwareRequest(partnerId, keyId, timestamp, nonce, signature,
                HardwareSyncGatewayService.V1_ENDPOINT, rawBody, req.community_id(), sandboxMode);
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
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<List<DeprecatedApiTelemetry>> getLaggards() {
        return ResponseEntity.ok(hardwareGatewayService.getDeprecatedLaggards());
    }

    @PutMapping("/api/v1/partners/deprecation/v1-sunset")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> toggleV1Sunset(@Valid @RequestBody V1SunsetRequest body) {
        boolean enabled = body.enabled();
        hardwareGatewayService.setV1SunsetEnabled(enabled);
        return ResponseEntity.ok(Map.of("v1SunsetEnabled", hardwareGatewayService.isV1SunsetEnabled()));
    }

    private <T> T parseAndValidate(String rawBody, Class<T> requestType) {
        final T request;
        try {
            request = objectMapper.readValue(rawBody, requestType);
        } catch (Exception ex) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed request body");
        }
        var violations = validator.validate(request);
        if (!violations.isEmpty()) {
            String fields = violations.stream().map(v -> v.getPropertyPath().toString())
                    .distinct().sorted().collect(Collectors.joining(", "));
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid request fields: " + fields);
        }
        return request;
    }

    private void authorizeHardwareRequest(String partnerId, String keyId, String timestamp, String nonce,
                                          String signature, String path, String rawBody, Long communityId,
                                          String sandboxMode) {
        if (governanceService == null) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Partner governance is not configured");
        }
        var verification = hmacService.verifyCanonicalRequest(partnerId, keyId, "POST", path,
                timestamp, nonce, rawBody, signature, Instant.now());
        if (!verification.valid()) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED,
                    "Partner request signature is invalid: " + verification.statusCode());
        }
        governanceService.authorizeAndMeter(partnerId, keyId, "hardware:sync", communityId,
                "true".equalsIgnoreCase(sandboxMode));
    }
}
