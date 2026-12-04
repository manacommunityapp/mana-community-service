package com.manacommunity.api.delivery.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.delivery.dto.*;
import com.manacommunity.api.delivery.service.ExpressDeliveryPartnerService;
import com.manacommunity.api.delivery.service.ExpressPartnerWebhookService;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.partnerapi.service.PartnerApiGovernanceService;
import com.manacommunity.api.partnerapi.service.PartnerHmacKeyRotationService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/partners/delivery")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Express Entry Partner API", description = "Specialized Domain APIs for Quick-Commerce and Delivery Aggregators (Zomato, Swiggy, Blinkit, Zepto, Amazon)")
public class ExpressDeliveryPartnerController {

    private final ExpressDeliveryPartnerService service;
    private final ExpressPartnerWebhookService webhookService;
    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final PartnerApiGovernanceService partnerGovernanceService;
    private final PartnerHmacKeyRotationService partnerHmacService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping("/notify")
    @Operation(
            summary = "Async partner webhook ingestion (Fast-Ack 202)",
            description = "Hardened webhook receiver for Blinkit, Zomato, and Swiggy with HMAC-SHA256 verification, replay window check, per-partner token bucket rate limiting (429 Retry-After), and isolated bulkhead async processing."
    )
    public ResponseEntity<PartnerWebhookAckResponse> notifyWebhook(
            @RequestBody String rawPayload,
            HttpServletRequest servletRequest,
            @RequestHeader(value = "X-Partner-ID", required = false) String partnerId,
            @RequestHeader(value = "X-Key-ID", required = false) String keyId,
            @RequestHeader(value = "X-Sandbox-Mode", required = false) String sandboxMode,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Event-ID", required = false) String eventId,
            @RequestHeader(value = "X-Signature", required = false) String signature) {

        PartnerWebhookNotifyRequest request;
        try {
            request = objectMapper.readValue(rawPayload, PartnerWebhookNotifyRequest.class);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed partner webhook JSON payload: " + ex.getMessage());
        }

        Set<ConstraintViolation<PartnerWebhookNotifyRequest>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw new IllegalArgumentException(violations.iterator().next().getMessage());
        }

        authorizeSignedPartnerRequest(servletRequest, rawPayload, partnerId, keyId, timestamp, nonce, signature,
                request.getCommunityId(), "delivery:write", sandboxMode);

        PartnerWebhookAckResponse ack = webhookService.acceptNotification(
                rawPayload, request, partnerId, timestamp, eventId, signature, true);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ack);
    }

    @ExceptionHandler(ExpressPartnerWebhookService.PartnerRateLimitException.class)
    public ResponseEntity<Map<String, Object>> handlePartnerRateLimit(
            ExpressPartnerWebhookService.PartnerRateLimitException ex) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("Retry-After", "5");
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .headers(headers)
                .body(Map.of(
                        "errorCode", ex.getErrorCode(),
                        "message", ex.getMessage(),
                        "status", 429
                ));
    }

    @PostMapping("/express-entry")
    @Operation(summary = "Register rider dispatch", description = "Invoked by delivery platforms when order is out for delivery. Pre-approves rider gate pass.")
    public ResponseEntity<ExpressEntryResponse> registerDispatch(
            @RequestBody String rawPayload,
            HttpServletRequest servletRequest,
            @RequestHeader(value = "X-Key-ID", required = false) String keyId,
            @RequestHeader(value = "X-Partner-ID", required = false) String partnerId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestHeader(value = "X-Sandbox-Mode", required = false) String sandboxMode) {

        ExpressEntryDispatchRequest request = readAndValidate(rawPayload, ExpressEntryDispatchRequest.class);
        authorizeSignedPartnerRequest(servletRequest, rawPayload, partnerId, keyId, timestamp, nonce, signature,
                request.getCommunityId(), "delivery:write", sandboxMode);

        log.info("Incoming Express Entry registration partnerId={} orderId={}", partnerId, request.getOrderId());
        ExpressEntryResponse response = service.registerDispatch(request, partnerId);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/express-entry/batch")
    @Operation(summary = "Register multi-order courier batch manifest", description = "Aggregates N packages across M distinct flats under one Master Manifest QR code (EXP-B-...) with flat-coalesced resident notifications.")
    public ResponseEntity<ExpressBatchManifestResponse> registerBatchDispatch(
            @RequestBody String rawPayload,
            HttpServletRequest servletRequest,
            @RequestHeader(value = "X-Key-ID", required = false) String keyId,
            @RequestHeader(value = "X-Partner-ID", required = false) String partnerId,
            @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Nonce", required = false) String nonce,
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestHeader(value = "X-Sandbox-Mode", required = false) String sandboxMode) {

        ExpressBatchDispatchRequest request = readAndValidate(rawPayload, ExpressBatchDispatchRequest.class);
        authorizeSignedPartnerRequest(servletRequest, rawPayload, partnerId, keyId, timestamp, nonce, signature,
                request.getCommunityId(), "delivery:write", sandboxMode);

        log.info("Incoming Express Batch dispatch partnerId={} packages={}", partnerId, request.getPackages().size());
        return ResponseEntity.ok(service.registerBatchDispatch(request, partnerId));
    }

    @PostMapping("/verify")
    @Operation(summary = "Fast gate clearance verification", description = "Invoked by guard scanners or gate kiosks to instantly verify entry tokens (e.g. EXP-7729).")
    @PreAuthorize("hasAnyRole('GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<ExpressVerifyResponse> verifyEntry(
            @Valid @RequestBody ExpressVerifyRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {

        requireCommunityMatch(request.getCommunityId());
        request.setCommunityId(TenantContext.requireCommunityId());
        log.info("Fast gate clearance verification for code={}", request.getEntryCode());
        ExpressVerifyResponse response = service.verifyEntry(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/batch/verify")
    @Operation(summary = "1-tap bulk batch manifest gate check-in", description = "Clears an entire multi-package courier manifest in a single guard tap.")
    @PreAuthorize("hasAnyRole('GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<ExpressBatchManifestResponse> verifyBatchManifest(
            @Valid @RequestBody ExpressVerifyRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {

        requireCommunityMatch(request.getCommunityId());
        request.setCommunityId(TenantContext.requireCommunityId());
        log.info("1-tap batch manifest verification for code={}", request.getEntryCode());
        return ResponseEntity.ok(service.verifyBatchManifest(request));
    }

    @PostMapping("/checkout")
    @Operation(summary = "Record rider exit", description = "Closes active gate pass when rider departs from the community.")
    @PreAuthorize("hasAnyRole('GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<ExpressVerifyResponse> checkoutExit(
            @Valid @RequestBody ExpressCheckoutRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {

        requireCommunityMatch(request.getCommunityId());
        request.setCommunityId(TenantContext.requireCommunityId());
        log.info("Rider exit checkout identifier={}", request.getIdentifier());
        ExpressVerifyResponse response = service.checkoutExit(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/batch/checkout")
    @Operation(summary = "Reconcile multi-order batch exit", description = "Marks delivered packages as DELIVERED and undelivered packages as RTO_CARRIED_OUT at gate exit.")
    @PreAuthorize("hasAnyRole('GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<ExpressBatchManifestResponse> reconcileBatchExit(
            @Valid @RequestBody ExpressBatchCheckoutRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {

        requireCommunityMatch(request.getCommunityId());
        request.setCommunityId(TenantContext.requireCommunityId());
        log.info("Batch manifest exit reconciliation manifestCode={}", request.getManifestCode());
        return ResponseEntity.ok(service.reconcileBatchExit(request));
    }

    @GetMapping("/society-rules/{communityId}")
    @Operation(summary = "Query society delivery rules", description = "Provides two-wheeler parking bays, speed limits, and quiet hours to rider navigation apps.")
    public ResponseEntity<SocietyGateRulesResponse> getSocietyGateRules(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {

        requireCommunityMatch(communityId);
        return ResponseEntity.ok(service.getSocietyGateRules(communityId));
    }

    @GetMapping("/active/{communityId}")
    @Operation(summary = "List active express deliveries", description = "Used by security guard consoles to monitor incoming pre-cleared orders.")
    @PreAuthorize("hasAnyRole('GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<List<ExpressEntryResponse>> getActiveDeliveries(
            @PathVariable Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {

        requireCommunityMatch(communityId);
        return ResponseEntity.ok(service.getActiveDeliveriesForCommunity(communityId));
    }

    @GetMapping("/preferences/{communityId}/{flatNumber}")
    @Operation(summary = "Get resident delivery preferences", description = "Returns auto-approval settings and doorstep instructions.")
    public ResponseEntity<ResidentDeliveryPreferenceDto> getPreferences(
            @PathVariable Long communityId,
            @PathVariable String flatNumber,
            @AuthenticationPrincipal UserPrincipal principal) {

        AppUser actor = requireUser(principal);
        requireResidentFlatOwner(actor, communityId, flatNumber);
        return ResponseEntity.ok(service.getPreferences(communityId, flatNumber));
    }

    @PutMapping("/preferences")
    @Operation(summary = "Update resident delivery preferences", description = "Updates auto-approval platform toggles and default leave-at-gate setting.")
    public ResponseEntity<ResidentDeliveryPreferenceDto> updatePreferences(
            @RequestBody ResidentDeliveryPreferenceDto dto,
            @AuthenticationPrincipal UserPrincipal principal) {

        AppUser actor = requireUser(principal);
        Long communityId = TenantContext.requireCommunityId();
        requireResidentFlatOwner(actor, communityId, actor.getFlatNo());
        dto.setUserId(actor.getId());
        dto.setCommunityId(communityId);
        dto.setFlatNumber(actor.getFlatNo());
        return ResponseEntity.ok(service.updatePreferences(actor.getId(), dto));
    }

    private <T> T readAndValidate(String rawPayload, Class<T> type) {
        T request;
        try {
            request = objectMapper.readValue(rawPayload, type);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed partner JSON payload.");
        }
        Set<ConstraintViolation<T>> violations = validator.validate(request);
        if (!violations.isEmpty()) throw new IllegalArgumentException(violations.iterator().next().getMessage());
        return request;
    }

    private void authorizeSignedPartnerRequest(HttpServletRequest request, String rawPayload,
                                               String partnerId, String keyId, String timestamp,
                                               String nonce, String signature, Long communityId,
                                               String scope, String sandboxMode) {
        PartnerHmacKeyRotationService.VerificationResult result = partnerHmacService.verifyCanonicalRequest(
                partnerId, keyId, request.getMethod(), request.getRequestURI(), timestamp, nonce,
                rawPayload, signature, null);
        if (!result.valid()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, result.reason());
        requirePartnerKey(partnerId, keyId, scope, communityId, sandboxMode);
    }

    private void requirePartnerKey(String partnerId, String keyId, String scope, Long communityId, String sandboxMode) {
        if (partnerId == null || partnerId.isBlank() || keyId == null || keyId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "X-Partner-ID and X-Key-ID are required.");
        }
        partnerGovernanceService.authorizeAndMeter(partnerId, keyId, scope, communityId,
                "true".equalsIgnoreCase(sandboxMode));
    }

    private AppUser requireUser(UserPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication is required.");
        return loggedInUserService.resolve(principal);
    }

    private void requireCommunityMatch(Long requestedCommunityId) {
        Long active = TenantContext.requireCommunityId();
        if (requestedCommunityId != null && !requestedCommunityId.equals(active)) {
            throw new AccessDeniedException("Requested community does not match the active tenant.");
        }
    }

    private void requireResidentFlatOwner(AppUser actor, Long communityId, String flatNumber) {
        requireCommunityMatch(communityId);
        if (actor.getCommunity() == null || !communityId.equals(actor.getCommunity().getId())
                || actor.getFlatNo() == null || flatNumber == null
                || !actor.getFlatNo().equalsIgnoreCase(flatNumber)) {
            throw new AccessDeniedException("Delivery preferences are only accessible to the resident assigned to this flat.");
        }
    }
}
