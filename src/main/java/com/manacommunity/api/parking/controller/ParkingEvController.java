package com.manacommunity.api.parking.controller;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.parking.entity.EvCharger;
import com.manacommunity.api.parking.entity.EvChargingSession;
import com.manacommunity.api.parking.entity.ParkingBay;
import com.manacommunity.api.parking.entity.ParkingBooking;
import com.manacommunity.api.parking.repository.EvChargerRepository;
import com.manacommunity.api.parking.repository.ParkingBayRepository;
import com.manacommunity.api.parking.service.EvChargerQueueService;
import com.manacommunity.api.parking.service.VisitorParkingService;
import com.manacommunity.api.parking.service.WrongParkingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/parking-ev")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ParkingEvController {

    private final VisitorParkingService visitorService;
    private final EvChargerQueueService evService;
    private final WrongParkingService violationService;
    private final ParkingBayRepository bayRepository;
    private final EvChargerRepository chargerRepository;

    // === Visitor Parking ===

    @PostMapping("/visitor/allocate")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','STAFF')")
    public ResponseEntity<VisitorParkingService.AllocationResult> allocateVisitor(@RequestBody Map<String, String> body) {
        return ResponseEntity.ok(visitorService.allocateVisitorBay(
                society(body),
                body.get("vehicleNumber"), body.get("vehicleType"),
                body.get("visitorName"), body.get("hostFlat"),
                body.get("preferredBasement")));
    }

    @PostMapping("/visitor/release")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','STAFF')")
    public ResponseEntity<VisitorParkingService.ReleaseResult> releaseParking(@RequestBody Map<String, String> body) {
        return ResponseEntity.ok(visitorService.releaseParking(
                society(body),
                body.get("vehicleNumber")));
    }

    @GetMapping("/status")
    public ResponseEntity<VisitorParkingService.ParkingStatus> getStatus(@RequestParam(required = false) Long communityId) {
        return ResponseEntity.ok(visitorService.getStatus(AccessRules.callersSociety(communityId)));
    }

    @GetMapping("/bays")
    public ResponseEntity<List<ParkingBay>> getBays(@RequestParam(required = false) Long communityId) {
        return ResponseEntity.ok(bayRepository.findByCommunityId(AccessRules.callersSociety(communityId)));
    }

    @PostMapping("/bays")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN')")
    public ResponseEntity<ParkingBay> createBay(@RequestBody ParkingBay bay) {
        // An id in the request would overwrite that bay, whichever society it belongs to.
        bay.setId(null);
        bay.setCommunityId(AccessRules.callersSociety(bay.getCommunityId()));
        return ResponseEntity.ok(bayRepository.save(bay));
    }

    // === EV Charging ===

    @PostMapping("/ev/reserve")
    public ResponseEntity<EvChargerQueueService.ReservationResult> reserveCharger(
            @RequestBody Map<String, String> body, @AuthenticationPrincipal UserPrincipal principal) {
        Long preferredCharger = body.containsKey("preferredChargerId") ? Long.valueOf(body.get("preferredChargerId")) : null;
        return ResponseEntity.ok(evService.reserveCharger(
                society(body),
                chargedFlat(principal, body.get("flatNumber")), principal.getId(),
                body.get("vehicleNumber"), preferredCharger));
    }

    @PostMapping("/ev/end-session/{sessionId}")
    public ResponseEntity<EvChargerQueueService.SessionEndResult> endSession(@PathVariable Long sessionId) {
        return ResponseEntity.ok(evService.endSession(sessionId));
    }

    @PostMapping("/ev/auto-cutoff")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN')")
    public ResponseEntity<List<EvChargerQueueService.AutoCutoffResult>> autoCutoff(@RequestParam(required = false) Long communityId) {
        return ResponseEntity.ok(evService.runAutoCutoff(AccessRules.callersSociety(communityId)));
    }

    @GetMapping("/ev/chargers")
    public ResponseEntity<List<EvCharger>> getChargers(@RequestParam(required = false) Long communityId) {
        return ResponseEntity.ok(evService.getChargers(AccessRules.callersSociety(communityId)));
    }

    @GetMapping("/ev/unbilled")
    public ResponseEntity<List<EvChargingSession>> getUnbilled(
            @RequestParam(required = false) Long communityId, @RequestParam String flatNumber,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (!AccessRules.isOffice(principal.getUser()) && !flatNumber.trim().equalsIgnoreCase(flatOf(principal))) {
            throw new UnauthorizedActionException("You can only see your own flat's charging sessions.");
        }
        return ResponseEntity.ok(evService.getUnbilledSessions(AccessRules.callersSociety(communityId), flatNumber));
    }

    @PostMapping("/ev/chargers")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN')")
    public ResponseEntity<EvCharger> createCharger(@RequestBody EvCharger charger) {
        charger.setId(null);
        charger.setCommunityId(AccessRules.callersSociety(charger.getCommunityId()));
        return ResponseEntity.ok(chargerRepository.save(charger));
    }

    // === Wrong Parking & Violations ===

    @PostMapping("/violation/report")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','STAFF')")
    public ResponseEntity<WrongParkingService.ViolationResult> reportViolation(
            @RequestBody Map<String, String> body, @AuthenticationPrincipal UserPrincipal principal) {
        Long scannedBayId = body.containsKey("scannedBayId") ? Long.valueOf(body.get("scannedBayId")) : null;
        return ResponseEntity.ok(violationService.reportViolation(
                society(body),
                body.get("vehicleNumber"), body.get("violationType"),
                scannedBayId, principal.getId()));
    }

    @GetMapping("/violation/check")
    public ResponseEntity<WrongParkingService.ViolationCheckResult> checkVehicle(
            @RequestParam(required = false) Long communityId, @RequestParam String vehicleNumber,
            @AuthenticationPrincipal UserPrincipal principal) {
        WrongParkingService.ViolationCheckResult result =
                violationService.checkVehicle(AccessRules.callersSociety(communityId), vehicleNumber);
        return ResponseEntity.ok(AccessRules.isGateOrOffice(principal.getUser()) ? result : result.withoutOwner());
    }

    @GetMapping("/violations")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','GUARD','STAFF')")
    public ResponseEntity<List<ParkingBooking>> getViolations(@RequestParam(required = false) Long communityId) {
        return ResponseEntity.ok(violationService.getActiveViolations(AccessRules.callersSociety(communityId)));
    }

    private static Long society(Map<String, String> body) {
        String requested = body.get("communityId");
        return AccessRules.callersSociety(requested == null || requested.isBlank() ? null : Long.valueOf(requested.trim()));
    }

    /** The flat a charge is billed to: a resident's is always their own; the office may charge for any. */
    private static String chargedFlat(UserPrincipal principal, String requested) {
        boolean chosen = requested != null && !requested.isBlank() && AccessRules.isOffice(principal.getUser());
        String flat = chosen ? requested.trim() : flatOf(principal);
        if (flat == null || flat.isBlank()) {
            throw new InvalidInputException("There is no flat on record to bill the charging to.");
        }
        return flat;
    }

    private static String flatOf(UserPrincipal principal) {
        return principal.getUser() == null || principal.getUser().getFlatNo() == null ? null
                : principal.getUser().getFlatNo().trim();
    }
}
