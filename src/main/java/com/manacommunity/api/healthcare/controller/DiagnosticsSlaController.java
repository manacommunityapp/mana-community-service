package com.manacommunity.api.healthcare.controller;

import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.healthcare.entity.DiagnosticsSla;
import com.manacommunity.api.healthcare.service.DiagnosticsSlaService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import com.manacommunity.api.healthcare.security.HealthRecordAccess;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/healthcare/diagnostics-sla", "/api/healthcare/diagnostics"})
@RequiredArgsConstructor
@PreAuthorize(HealthRecordAccess.OFFICE)
public class DiagnosticsSlaController {

    private final DiagnosticsSlaService slaService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<DiagnosticsSla> create(
            @RequestBody DiagnosticsSla sla,
            @AuthenticationPrincipal UserPrincipal principal) {
        sla.setId(null);
        sla.setCommunityId(principal.getCommunityId());
        return ResponseEntity.status(201).body(slaService.create(sla));
    }

    @PutMapping("/{id}/delivered")
    public ResponseEntity<DiagnosticsSla> markDelivered(@PathVariable Long id,
                                                        @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnSociety(id, principal);
        return ResponseEntity.ok(slaService.markReportDelivered(id));
    }

    @PutMapping("/{id}/escalate")
    public ResponseEntity<DiagnosticsSla> escalate(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnSociety(id, principal);
        return ResponseEntity.ok(slaService.escalate(id, body.get("notes")));
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<DiagnosticsSla> updateStatus(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        requireOwnSociety(id, principal);
        String status = body != null ? body.get("status") : null;
        String notesOrUrl = body != null ? (body.get("resultsUrl") != null ? body.get("resultsUrl") : body.get("notes")) : null;
        return ResponseEntity.ok(slaService.updateStatus(id, status, notesOrUrl));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping
    public ResponseEntity<List<DiagnosticsSla>> list(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(slaService.getByCommunity(principal.getCommunityId()));
    }

    @PreAuthorize(HealthRecordAccess.OFFICE_VIEW)
    @GetMapping({"/breaches", "/breached"})
    public ResponseEntity<List<DiagnosticsSla>> breaches(
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long scopedCid = HealthRecordAccess.societyFor(principal, communityId);
        return ResponseEntity.ok(slaService.getBreaches(scopedCid));
    }

    @PreAuthorize(HealthRecordAccess.REPORTS_FOR_PATIENT_ID)
    @GetMapping("/patient/{patientId}")
    public ResponseEntity<List<DiagnosticsSla>> forPatient(
            @PathVariable Long patientId,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(slaService.getByPatient(principal.getCommunityId(), patientId));
    }

    private void requireOwnSociety(Long id, UserPrincipal principal) {
        slaService.communityOf(id).ifPresent(owner ->
                AccessRules.requireSociety(loggedInUserService.resolve(principal), owner, "Diagnostics record"));
    }
}
