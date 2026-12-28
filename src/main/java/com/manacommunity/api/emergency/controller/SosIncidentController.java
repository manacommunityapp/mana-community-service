package com.manacommunity.api.emergency.controller;

import com.manacommunity.api.emergency.dto.*;
import com.manacommunity.api.emergency.entity.GateLockdownLog;
import com.manacommunity.api.emergency.service.SosIncidentService;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/emergency", "/api/v1/emergency"})
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class SosIncidentController {

    private final SosIncidentService sosService;
    private final LoggedInUserService loggedInUserService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.emergency.service.CompactSosAndEvacuationService compactEvacService;

    private final com.manacommunity.api.emergency.service.EmergencyBroadcastService broadcastService;
    private final com.manacommunity.api.emergency.service.EmergencyContactDirectory contactDirectory;
    private final com.manacommunity.api.emergency.service.SosCaseworkService casework;

    @PostMapping("/broadcast")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<?> broadcast(
            @RequestBody java.util.Map<String, Object> req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long requestedCommunityId = req.containsKey("communityId") && req.get("communityId") != null
                ? Long.valueOf(req.get("communityId").toString()) : null;
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, requestedCommunityId);
        return ResponseEntity.ok(broadcastService.broadcast(loggedInUserService.resolve(principal), communityId,
                text(req, "message"), text(req, "severity"), channels(req)));
    }

    private static String text(java.util.Map<String, Object> req, String key) {
        Object value = req.get(key);
        return value == null ? null : value.toString();
    }

    private static java.util.List<String> channels(java.util.Map<String, Object> req) {
        return req.get("channels") instanceof java.util.List<?> list
                ? list.stream().map(String::valueOf).toList() : java.util.List.of();
    }

    @PostMapping({"/sos/trigger", "/sos"})
    public ResponseEntity<SosIncidentResponse> triggerSos(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody SosTriggerRequest request
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.triggerSos(user, request));
    }

    @PostMapping("/sos/{id}/acknowledge")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<SosIncidentResponse> acknowledgeSos(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.acknowledgeSos(user, id));
    }

    @PostMapping("/sos/{id}/dispatch")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<SosIncidentResponse> dispatchGuard(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestParam(required = false) String notes
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.dispatchGuard(id, user, notes));
    }

    @PostMapping("/sos/{id}/arrived")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<SosIncidentResponse> recordArrival(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestParam(required = false) String notes
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.recordGuardArrival(user, id, notes));
    }

    /** Security staff, or the resident who raised it (resolved / false alarm only; checked in the service). */
    @PostMapping("/sos/{id}/resolve")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<SosIncidentResponse> resolveSos(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody SosResolveRequest request
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.resolveSos(user, id, request));
    }

    @GetMapping({"/sos/active", "/active"})
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<List<SosIncidentResponse>> getActiveIncidents(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.getActiveIncidents(user.getCommunity().getId()));
    }

    @GetMapping("/sos/my")
    public ResponseEntity<List<SosIncidentResponse>> getMyIncidents(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.getMyIncidents(user.getId()));
    }

    @GetMapping("/sos/history")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<Page<SosIncidentResponse>> getIncidentHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.getIncidentHistory(user.getCommunity().getId(), page, size));
    }

    @GetMapping("/contacts")
    public ResponseEntity<List<com.manacommunity.api.emergency.service.EmergencyContactDirectory.Contact>> getEmergencyContacts(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(contactDirectory.forCommunity(user.getCommunity().getId()));
    }

    @GetMapping("/sos/{id}/updates")
    public ResponseEntity<List<com.manacommunity.api.emergency.service.SosCaseworkService.NoteView>> getUpdates(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable Long id) {
        return ResponseEntity.ok(casework.notes(loggedInUserService.resolve(principal), id));
    }

    @PostMapping("/sos/{id}/updates")
    public ResponseEntity<com.manacommunity.api.emergency.service.SosCaseworkService.NoteView> addUpdate(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable Long id,
            @RequestBody java.util.Map<String, String> body) {
        return ResponseEntity.ok(casework.addNote(loggedInUserService.resolve(principal), id, body.get("note")));
    }

    @PostMapping("/sos/{id}/escalate")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<Map<String, Object>> escalateSos(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body
    ) {
        ErpTenantGuard.requireCommunityId(principal);
        sosService.escalateSos(loggedInUserService.resolve(principal), id);
        return ResponseEntity.ok(Map.of("id", id, "status", "ESCALATED",
                "escalatedAt", java.time.LocalDateTime.now().toString()));
    }

    @PostMapping("/sos/{id}/eta")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<SosIncidentResponse> updateEta(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody java.util.Map<String, Object> body
    ) {
        Object eta = body.get("etaMinutes") != null ? body.get("etaMinutes") : body.get("eta");
        if (eta == null) {
            throw new com.manacommunity.api.exception.InvalidInputException("etaMinutes is required.");
        }
        return ResponseEntity.ok(casework.setArrivalEstimate(
                loggedInUserService.resolve(principal), id, Integer.parseInt(eta.toString().trim())));
    }

    @PostMapping("/sos/{id}/on-scene")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<SosIncidentResponse> recordOnScene(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestParam(required = false) String notes
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.recordGuardArrival(user, id, notes));
    }

    @PostMapping("/lockdown")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY')")
    public ResponseEntity<GateLockdownLog> executeGateLockdown(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody GateLockdownRequest request
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.executeGateLockdown(user, request));
    }

    @PostMapping("/sos/compact")
    public ResponseEntity<com.manacommunity.api.emergency.service.CompactSosAndEvacuationService.CompactSosIngestResult> ingestCompactSos(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body
    ) {
        if (compactEvacService == null) return ResponseEntity.notFound().build();
        AppUser user = loggedInUserService.resolve(principal);
        String rawFrame = body.get("rawFrame").toString();
        String ingestChannel = body.getOrDefault("ingestChannel", "COMPACT_2G").toString();
        Long nearestGuardId = body.containsKey("nearestGuardId") && body.get("nearestGuardId") != null
                ? Long.valueOf(body.get("nearestGuardId").toString())
                : null;
        return ResponseEntity.ok(compactEvacService.ingestCompactSos(
                rawFrame, ingestChannel, user, user.getCommunity(), nearestGuardId));
    }

    @PostMapping("/evacuation/broadcast")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<com.manacommunity.api.emergency.service.CompactSosAndEvacuationService.EvacuationDispatchResult> triggerTowerEvacuation(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body
    ) {
        if (compactEvacService == null) return ResponseEntity.notFound().build();
        Long requestedCommunityId = body.containsKey("communityId") && body.get("communityId") != null
                ? Long.valueOf(body.get("communityId").toString()) : null;
        Long communityId = ErpTenantGuard.resolveScopedCommunityId(principal, requestedCommunityId);
        String towerBlock = body.get("towerBlock").toString();
        String emergencyType = body.getOrDefault("emergencyType", "GAS_LEAK").toString();
        String message = body.get("message").toString();
        String assemblyPoint = body.getOrDefault("assemblyPoint", "Main Assembly Lawn").toString();
        return ResponseEntity.ok(compactEvacService.triggerTowerEvacuationBroadcast(
                communityId, towerBlock, emergencyType, message, assemblyPoint, ErpTenantGuard.requireUserId(principal)));
    }

    @GetMapping("/evacuation/{broadcastId}/muster")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<Map<String, Object>> getEvacuationMuster(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long broadcastId) {
        if (compactEvacService == null) return ResponseEntity.notFound().build();
        ErpTenantGuard.requireSameCommunity(principal, compactEvacService.resolveBroadcastCommunityId(broadcastId));
        return ResponseEntity.ok(compactEvacService.getMusterSummary(broadcastId));
    }

    @PostMapping("/evacuation/muster/{entryId}/safe")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')")
    public ResponseEntity<com.manacommunity.api.emergency.entity.EvacuationMusterRoster> markSafe(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long entryId
    ) {
        if (compactEvacService == null) return ResponseEntity.notFound().build();
        ErpTenantGuard.requireSameCommunity(principal, compactEvacService.resolveMusterCommunityId(entryId));
        return ResponseEntity.ok(compactEvacService.markSafeAtAssembly(entryId));
    }
}