package com.manacommunity.api.emergency.controller;

import com.manacommunity.api.emergency.dto.SosResolveRequest;
import com.manacommunity.api.emergency.dto.SosTriggerRequest;
import com.manacommunity.api.emergency.service.SosIncidentService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/api/v1/emergency")
@RequiredArgsConstructor
public class EmergencySosAliasController {

    private static final String RESPONDERS = "hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN',"
            + "'ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','SECURITY','SECURITY_GUARD','SECURITY_STAFF','STAFF')";

    private final SosIncidentService sosService;
    private final LoggedInUserService loggedInUserService;
    private final com.manacommunity.api.emergency.service.EmergencyBroadcastService broadcastService;

    @PostMapping("/broadcast")
    @org.springframework.security.access.prepost.PreAuthorize(RESPONDERS)
    public ResponseEntity<?> broadcast(
            @RequestBody java.util.Map<String, Object> req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = com.manacommunity.api.security.CommunityStaff.communityOf(user);
        Object channels = req.get("channels");
        return ResponseEntity.ok(broadcastService.broadcast(user, communityId,
                req.get("message") == null ? null : req.get("message").toString(),
                req.get("severity") == null ? null : req.get("severity").toString(),
                channels instanceof java.util.List<?> list ? list.stream().map(String::valueOf).toList() : java.util.List.of()));
    }

    @PostMapping("/sos/trigger")
    public ResponseEntity<?> triggerSos(
            @RequestBody SosTriggerRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.triggerSos(user, request));
    }

    @PostMapping("/sos/{id}/resolve")
    @org.springframework.security.access.prepost.PreAuthorize(RESPONDERS)
    public ResponseEntity<?> resolveSos(
            @PathVariable Long id,
            @RequestBody SosResolveRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.resolveSos(user, id, request));
    }

    @PostMapping("/sos/{id}/acknowledge")
    @org.springframework.security.access.prepost.PreAuthorize(RESPONDERS)
    public ResponseEntity<?> acknowledgeSos(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.acknowledgeSos(user, id));
    }

    @GetMapping("/sos/active")
    @org.springframework.security.access.prepost.PreAuthorize(RESPONDERS)
    public ResponseEntity<?> activeIncidents(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(sosService.getActiveIncidents(user.getCommunity().getId()));
    }
}
