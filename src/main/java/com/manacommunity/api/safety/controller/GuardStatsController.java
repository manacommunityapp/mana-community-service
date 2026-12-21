package com.manacommunity.api.safety.controller;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.safety.repository.SecurityIncidentRepository;
import com.manacommunity.api.sync.GateTabletService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import com.manacommunity.api.visitor.service.VisitorPassService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping({"/api/guard", "/api/security"})
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','VISITORS_ADMIN','GUARD','SECURITY','STAFF')")
@RequiredArgsConstructor
public class GuardStatsController {

    private final VisitorPassRepository visitorRepo;
    private final SecurityIncidentRepository incidentRepo;
    private final LoggedInUserService loggedInUserService;
    private final GateTabletService gateTabletService;

    @Autowired(required = false)
    private VisitorPassService visitorPassService;

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();
        LocalDateTime endOfDay = startOfDay.plusDays(1);

        long visitorsToday = visitorRepo.countTodayVisitors(communityId, startOfDay, endOfDay);
        long pendingEntry  = visitorRepo.countByCommunityIdAndStatus(communityId, VisitorPass.PassStatus.APPROVED);
        long vehiclesIn    = visitorRepo.countVehiclesIn(communityId);
        long deliveries    = visitorRepo.countTodayDeliveries(communityId, startOfDay, endOfDay);
        long openIncidents = incidentRepo.countOpenByCommunityId(communityId);

        return ResponseEntity.ok(Map.of(
                "visitorsToday", visitorsToday,
                "pendingEntry",  pendingEntry,
                "vehiclesIn",    vehiclesIn,
                "deliveries",    deliveries,
                "openIncidents", openIncidents
        ));
    }

    @PostMapping("/alerts")
    public ResponseEntity<Map<String, Object>> raiseAlert(
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        AppUser user = loggedInUserService.resolve(principal);
        String message = body.getOrDefault("message", "");
        log.info("Guard alert raised by userId={} community={}: {}",
                user.getId(), communityId, message);
        return ResponseEntity.ok(Map.of(
                "status",    "SENT",
                "message",   message,
                "raisedBy",  user.getFullName(),
                "raisedAt",  LocalDateTime.now().toString()
        ));
    }

    @GetMapping("/alerts")
    public ResponseEntity<List<Map<String, Object>>> getAlerts(
            @AuthenticationPrincipal UserPrincipal principal) {
        ErpTenantGuard.requireCommunityId(principal);
        return ResponseEntity.ok(List.of());
    }

    @GetMapping("/visitors")
    public ResponseEntity<?> getVisitors(
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        if (visitorPassService != null) {
            return ResponseEntity.ok(visitorPassService.getCommunityPasses(communityId));
        }
        return ResponseEntity.ok(List.of());
    }

    @PutMapping("/visitors/{id}/check-in")
    public ResponseEntity<Map<String, Object>> checkInVisitor(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body,
            @RequestHeader(value = GateTabletService.DEVICE_HEADER, required = false) String gateDevice,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        verifyVisitorCommunity(principal, id);
        if (visitorPassService != null) {
            String gate = body != null && body.get("gate") != null ? body.get("gate").toString() : null;
            visitorPassService.checkIn(id, gateTabletService.resolveGate(principal.getCommunityId(), gateDevice, gate), user.getFullName(), null);
        }
        return ResponseEntity.ok(Map.of("id", id, "status", "CHECKED_IN",
                "checkedInAt", LocalDateTime.now().toString()));
    }

    @PutMapping("/visitors/{id}/check-out")
    public ResponseEntity<Map<String, Object>> checkOutVisitor(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body,
            @RequestHeader(value = GateTabletService.DEVICE_HEADER, required = false) String gateDevice,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        verifyVisitorCommunity(principal, id);
        if (visitorPassService != null) {
            String gate = body != null && body.get("gate") != null ? body.get("gate").toString() : null;
            visitorPassService.checkOut(id, gateTabletService.resolveGate(principal.getCommunityId(), gateDevice, gate), user.getFullName());
        }
        return ResponseEntity.ok(Map.of("id", id, "status", "CHECKED_OUT",
                "checkedOutAt", LocalDateTime.now().toString()));
    }

    @PutMapping("/visitors/{id}/deny")
    public ResponseEntity<Map<String, Object>> denyVisitor(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        verifyVisitorCommunity(principal, id);
        if (visitorPassService != null) {
            visitorPassService.denyPass(id, user.getFullName());
        }
        return ResponseEntity.ok(Map.of("id", id, "status", "DENIED",
                "deniedAt", LocalDateTime.now().toString()));
    }

    private void verifyVisitorCommunity(UserPrincipal principal, Long visitorPassId) {
        VisitorPass pass = visitorRepo.findById(visitorPassId)
                .orElseThrow(() -> new IllegalArgumentException("VisitorPass not found: " + visitorPassId));
        ErpTenantGuard.requireSameCommunity(principal, pass.getCommunity() != null ? pass.getCommunity().getId() : null);
    }

    private Map<String, Object> emptyStats() {
        return Map.of(
                "visitorsToday", 0L,
                "pendingEntry",  0L,
                "vehiclesIn",    0L,
                "deliveries",    0L,
                "openIncidents", 0L
        );
    }
}
