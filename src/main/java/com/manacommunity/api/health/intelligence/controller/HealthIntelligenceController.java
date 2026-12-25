package com.manacommunity.api.health.intelligence.controller;

import com.manacommunity.api.health.intelligence.dto.HealthIntelligenceDtos.*;
import com.manacommunity.api.health.intelligence.service.HealthIntelligenceService;
import com.manacommunity.api.platform.tenant.TenantContextHolder;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping({"/api/health/intelligence", "/api/v1/health/intelligence"})
@PreAuthorize("isAuthenticated()")
public class HealthIntelligenceController {

    private final HealthIntelligenceService service;

    public HealthIntelligenceController(HealthIntelligenceService service) {
        this.service = service;
    }

    @GetMapping("/overview")
    public ResponseEntity<HealthOverviewDto> getOverview(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) UUID patientId) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.getOverview(resolveTenantId(principal, tenantId), uid, isAdmin(principal), patientId));
    }

    @GetMapping("/biomarkers/catalog")
    public ResponseEntity<List<BiomarkerCatalogItemDto>> getCatalog(
            @RequestParam(required = false) String category) {
        return ResponseEntity.ok(service.getBiomarkerCatalog(category));
    }

    @PostMapping("/reports/extract")
    public ResponseEntity<ReportExtractionDto> extractFromText(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @Valid @RequestBody ExtractReportRequest request) {
        Long uid = requireUserId(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.extractFromText(resolveTenantId(principal, tenantId), uid, isAdmin(principal), request));
    }

    @PostMapping(value = "/reports/upload-extract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ReportExtractionDto> uploadAndExtract(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestParam UUID patientId,
            @RequestParam(required = false) Long medicalRecordId,
            @RequestParam(required = false) String labName,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate reportDate,
            @RequestPart("file") MultipartFile file) throws IOException {
        Long uid = requireUserId(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.extractFromBytes(
                        resolveTenantId(principal, tenantId), uid, isAdmin(principal),
                        patientId, medicalRecordId, labName, reportDate,
                        file.getOriginalFilename(), file.getBytes()));
    }

    @GetMapping("/extractions/{patientId}")
    public ResponseEntity<List<ReportExtractionDto>> listExtractions(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID patientId) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.listExtractions(resolveTenantId(principal, tenantId), uid, isAdmin(principal), patientId));
    }

    @PostMapping("/extractions/{extractionUuid}/verify")
    public ResponseEntity<List<BiomarkerObservationDto>> verifyExtraction(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID extractionUuid,
            @Valid @RequestBody VerifyExtractionRequest request) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.verifyAndSaveExtraction(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), extractionUuid, request));
    }

    @PostMapping("/observations")
    public ResponseEntity<BiomarkerObservationDto> addObservation(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @Valid @RequestBody CreateBiomarkerObservationRequest request) {
        Long uid = requireUserId(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.addObservation(resolveTenantId(principal, tenantId), uid, isAdmin(principal), request));
    }

    @GetMapping("/observations/{patientId}")
    public ResponseEntity<List<BiomarkerObservationDto>> getObservations(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID patientId,
            @RequestParam(required = false) String category) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.getObservations(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), patientId, category));
    }

    @GetMapping("/observations/{patientId}/{code}/trend")
    public ResponseEntity<BiomarkerTrendDto> getTrend(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID patientId,
            @PathVariable String code) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.getBiomarkerTrend(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), patientId, code));
    }

    @GetMapping("/reports/compare")
    public ResponseEntity<CompareReportsResponse> compareReports(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestParam UUID patientId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate baselineDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate comparisonDate) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.compareReports(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), patientId, baselineDate, comparisonDate));
    }

    @GetMapping("/export/{patientId}")
    public ResponseEntity<HealthExportBundleDto> exportHealthSummary(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID patientId) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.exportHealthSummary(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), patientId));
    }

    @GetMapping("/medications/{patientId}")
    public ResponseEntity<List<MedicationSupplementDto>> listMedications(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID patientId) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.listMedications(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), patientId));
    }

    @PostMapping("/medications")
    public ResponseEntity<MedicationSupplementDto> addMedication(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @Valid @RequestBody CreateMedicationSupplementRequest request) {
        Long uid = requireUserId(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.addMedication(resolveTenantId(principal, tenantId), uid, isAdmin(principal), request));
    }

    @PatchMapping("/medications/{itemUuid}/active")
    public ResponseEntity<MedicationSupplementDto> toggleMedication(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID itemUuid,
            @RequestParam boolean active) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.setMedicationActive(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), itemUuid, active));
    }

    @GetMapping("/consents")
    public ResponseEntity<List<ConsentGrantDto>> listConsents(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) UUID patientId) {
        Long uid = requireUserId(principal);
        Long resolvedTenant = resolveTenantId(principal, tenantId);
        if (patientId != null) {
            return ResponseEntity.ok(service.listConsents(resolvedTenant, uid, isAdmin(principal), patientId));
        }
        return ResponseEntity.ok(service.listAllMyConsents(resolvedTenant, uid));
    }

    @PostMapping("/consents")
    public ResponseEntity<ConsentGrantDto> grantConsent(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @Valid @RequestBody CreateConsentGrantRequest request) {
        Long uid = requireUserId(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.grantConsent(resolveTenantId(principal, tenantId), uid, isAdmin(principal), request));
    }

    @DeleteMapping("/consents/{grantUuid}")
    public ResponseEntity<ConsentGrantDto> revokeConsent(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID grantUuid) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.revokeConsent(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), grantUuid));
    }

    @GetMapping("/consents/shared-with-me")
    public ResponseEntity<List<SharedPatientRecordsDto>> listSharedWithMe(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.listSharedForGrantee(resolveTenantId(principal, tenantId), uid));
    }

    @GetMapping("/access-logs")
    public ResponseEntity<List<AccessLogEntryDto>> getAccessLogs(@AuthenticationPrincipal UserPrincipal principal) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.getAccessLogs(uid));
    }

    @GetMapping("/ai/sessions")
    public ResponseEntity<List<AiSessionDto>> listAiSessions(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.listAiSessions(resolveTenantId(principal, tenantId), uid));
    }

    @PostMapping("/ai/sessions")
    public ResponseEntity<AiSessionDto> createAiSession(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @Valid @RequestBody CreateAiSessionRequest request) {
        Long uid = requireUserId(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createAiSession(resolveTenantId(principal, tenantId), uid, isAdmin(principal), request));
    }

    @GetMapping("/ai/sessions/{sessionUuid}/messages")
    public ResponseEntity<List<AiMessageDto>> getAiMessages(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID sessionUuid) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.getAiMessages(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), sessionUuid));
    }

    @PostMapping("/ai/sessions/{sessionUuid}/messages")
    public ResponseEntity<AiMessageDto> askAiAssistant(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) Long tenantId,
            @PathVariable UUID sessionUuid,
            @Valid @RequestBody AskAiRequest request) {
        Long uid = requireUserId(principal);
        return ResponseEntity.ok(service.askAiAssistant(
                resolveTenantId(principal, tenantId), uid, isAdmin(principal), sessionUuid, request));
    }

    private Long requireUserId(UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return principal.getId();
    }

    private Long resolveTenantId(UserPrincipal principal, Long requestedTenantId) {
        Long activeTenant = TenantContextHolder.get();
        boolean isSuperAdmin = principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        Long callerTenant = activeTenant != null ? activeTenant : principal.getCommunityId();
        if (isSuperAdmin) {
            return requestedTenantId != null ? requestedTenantId : (callerTenant != null ? callerTenant : 1L);
        }
        if (requestedTenantId != null && callerTenant != null && !callerTenant.equals(requestedTenantId)) {
            throw new AccessDeniedException("Cross-tenant health access denied for tenant " + requestedTenantId);
        }
        if (callerTenant == null) {
            throw new AccessDeniedException("Active community context is required");
        }
        return callerTenant;
    }

    private boolean isAdmin(UserPrincipal principal) {
        return principal != null && principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority())
                        || "ROLE_ADMIN".equals(a.getAuthority())
                        || "ROLE_COMMUNITY_ADMIN".equals(a.getAuthority()));
    }
}
