package com.manacommunity.api.parking.controller;

import com.manacommunity.api.parking.dto.*;
import com.manacommunity.api.parking.entity.ParkingVisitorPass;
import com.manacommunity.api.parking.repository.ParkingVisitorPassRepository;
import com.manacommunity.api.parking.service.ParkingCommunityOperationsService;
import com.manacommunity.api.parking.service.ParkingService;
import com.manacommunity.api.parking.service.ParkingSlotService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

import static com.manacommunity.api.constants.PermissionConstants.MANAGE_PARKING;
import static com.manacommunity.api.constants.PermissionConstants.VIEW_PARKING;

@RestController
@RequestMapping({"/api/parking", "/parking"})
@RequiredArgsConstructor
@Tag(name = "Parking", description = "Parking management APIs")
public class ParkingController {

    private final ParkingService parkingService;
    private final ParkingSlotService parkingSlotService;
    private final ParkingVisitorPassRepository visitorPassRepo;
    private final ParkingCommunityOperationsService operationsService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    // ── Spots (main's ParkingService) ───────────────────────────────

    @GetMapping("/spots")
    public ResponseEntity<List<ParkingSpotDto>> getSpots(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String level) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parkingService.getSpots(user, type, status, level));
    }

    @GetMapping("/my-spots")
    public ResponseEntity<List<ParkingSpotDto>> getMySpots(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parkingService.getMySpots(user));
    }

    @PostMapping("/reserve")
    public ResponseEntity<ParkingSpotDto> reserveSpot(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ReserveSpotRequest request) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parkingService.reserveSpot(user, request));
    }

    @GetMapping("/visitor-pass")
    public ResponseEntity<List<VisitorPassDto>> getMyVisitorPasses(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<VisitorPassDto> passes = visitorPassRepo.findByUserId(user.getId()).stream()
                .map(p -> VisitorPassDto.builder()
                        .id(p.getId())
                        .passCode(p.getPassCode())
                        .visitorName(p.getVisitorName())
                        .visitorPhone(p.getVisitorPhone())
                        .vehicleNumber(p.getVehicleNumber())
                        .vehicleType(p.getVehicleType())
                        .spotId(p.getSpot() != null ? p.getSpot().getId() : null)
                        .spotNumber(p.getSpot() != null ? p.getSpot().getSpotNumber() : null)
                        .validFrom(p.getValidFrom())
                        .validUntil(p.getValidUntil())
                        .purpose(p.getPurpose())
                        .status(p.getStatus())
                        .build())
                .toList();
        return ResponseEntity.ok(passes);
    }

    @PostMapping("/visitor-pass")
    public ResponseEntity<VisitorPassDto> createVisitorPass(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody VisitorPassRequest request) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(parkingService.createVisitorPass(user, request));
    }

    // ── Slots ────────────────────────────────────────────────────────

    @GetMapping("/slots")
    public ResponseEntity<List<ParkingSlotResponse>> getSlots(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_PARKING);
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parkingSlotService.getSlots(caller.getCommunity().getId()));
    }

    @GetMapping("/slots/available")
    public ResponseEntity<List<ParkingSlotResponse>> getAvailableSlots(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_PARKING);
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parkingSlotService.getAvailableSlots(caller.getCommunity().getId()));
    }

    @PostMapping("/slots")
    public ResponseEntity<ParkingSlotResponse> createSlot(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ParkingSlotRequest request) {
        permissionCheckService.requireAnyPermission(principal, MANAGE_PARKING);
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(parkingSlotService.createSlot(caller, request));
    }

    @PutMapping("/slots/{id}")
    public ResponseEntity<ParkingSlotResponse> updateSlot(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ParkingSlotRequest request) {
        permissionCheckService.requireAnyPermission(principal, MANAGE_PARKING);
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parkingSlotService.updateSlot(caller, id, request));
    }

    @PostMapping("/slots/{id}/assign")
    public ResponseEntity<ParkingSlotResponse> assignSlot(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestParam Long userId) {
        permissionCheckService.requireAnyPermission(principal, MANAGE_PARKING);
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parkingSlotService.assignSlot(id, userId, caller));
    }

    @PostMapping("/slots/{id}/release")
    public ResponseEntity<ParkingSlotResponse> releaseSlot(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        permissionCheckService.requireAnyPermission(principal, MANAGE_PARKING);
        return ResponseEntity.ok(parkingSlotService.releaseSlot(loggedInUserService.resolve(principal), id));
    }

    @DeleteMapping("/slots/{id}")
    public ResponseEntity<Void> deleteSlot(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        permissionCheckService.requireAnyPermission(principal, MANAGE_PARKING);
        parkingSlotService.deleteSlot(loggedInUserService.resolve(principal), id);
        return ResponseEntity.noContent().build();
    }

    // ── Vehicles ─────────────────────────────────────────────────────

    @GetMapping("/vehicles")
    public ResponseEntity<List<ResidentVehicleResponse>> getVehicles(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_PARKING);
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parkingSlotService.getVehicles(caller.getCommunity().getId()));
    }

    @GetMapping("/vehicles/mine")
    public ResponseEntity<List<ResidentVehicleResponse>> getMyVehicles(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(parkingSlotService.getMyVehicles(caller.getId()));
    }

    @PostMapping("/vehicles")
    public ResponseEntity<ResidentVehicleResponse> registerVehicle(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ResidentVehicleRequest request) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(parkingSlotService.registerVehicle(caller, request));
    }

    @PutMapping("/vehicles/{id}")
    public ResponseEntity<ResidentVehicleResponse> updateVehicle(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ResidentVehicleRequest request) {
        AppUser caller = loggedInUserService.resolve(principal);
        boolean managesParking = permissionCheckService.hasAnyPermission(principal, MANAGE_PARKING);
        return ResponseEntity.ok(parkingSlotService.updateVehicle(caller, managesParking, id, request));
    }

    @DeleteMapping("/vehicles/{id}")
    public ResponseEntity<Void> deleteVehicle(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        AppUser caller = loggedInUserService.resolve(principal);
        boolean managesParking = permissionCheckService.hasAnyPermission(principal, MANAGE_PARKING);
        parkingSlotService.deleteVehicle(caller, managesParking, id);
        return ResponseEntity.noContent().build();
    }

    // ── Mobile-required endpoints not yet in base controller ──────────────────

    @PostMapping("/slots/reserve")
    public ResponseEntity<Map<String, Object>> reserveSlotFlat(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(operationsService.reserveSlot(caller, body));
    }

    @GetMapping("/occupancy")
    public ResponseEntity<Map<String, Object>> getOccupancy(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_PARKING);
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(operationsService.getOccupancy(caller.getCommunity().getId()));
    }

    @GetMapping("/analytics")
    public ResponseEntity<Map<String, Object>> getAnalytics(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String period) {
        permissionCheckService.requireAnyPermission(principal, VIEW_PARKING);
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(operationsService.getAnalytics(caller.getCommunity().getId(), period));
    }

    // ── Marketplace (peer-to-peer slot rental) ────────────────────────────────

    @GetMapping("/marketplace/listings")
    public ResponseEntity<List<Map<String, Object>>> getMarketplaceListings(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(operationsService.getMarketplaceListings(caller.getCommunity().getId()));
    }

    @PostMapping("/marketplace/listings")
    public ResponseEntity<Map<String, Object>> createListing(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(operationsService.createMarketplaceListing(caller, body));
    }

    @PostMapping({"/marketplace/book", "/marketplace/bookings"})
    public ResponseEntity<Map<String, Object>> bookMarketplaceListing(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(operationsService.bookMarketplaceListing(caller, body));
    }

    @GetMapping({"/marketplace/my-bookings", "/marketplace/bookings/my"})
    public ResponseEntity<List<Map<String, Object>>> myMarketplaceBookings(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(operationsService.myMarketplaceBookings(caller));
    }

    // ── Violations ────────────────────────────────────────────────────────────

    @GetMapping("/violations")
    public ResponseEntity<List<Map<String, Object>>> getViolations(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(operationsService.getViolations(caller.getCommunity().getId()));
    }

    @PostMapping("/violations")
    public ResponseEntity<Map<String, Object>> reportViolation(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(operationsService.reportViolation(caller, body));
    }

    // ── Whitelist ─────────────────────────────────────────────────────────────

    @GetMapping("/whitelist")
    public ResponseEntity<List<Map<String, Object>>> getWhitelist(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(operationsService.getWhitelist(caller.getCommunity().getId()));
    }

    @PostMapping("/whitelist")
    public ResponseEntity<Map<String, Object>> addToWhitelist(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(operationsService.addToWhitelist(caller, body));
    }

    // ── Waitlist ──────────────────────────────────────────────────────────────

    @GetMapping("/waitlist")
    public ResponseEntity<List<Map<String, Object>>> getWaitlist(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(operationsService.getWaitlist(caller.getCommunity().getId()));
    }

    @PostMapping("/waitlist")
    public ResponseEntity<Map<String, Object>> joinWaitlist(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(operationsService.joinWaitlist(caller, body));
    }

    @DeleteMapping("/waitlist/{id}")
    public ResponseEntity<Map<String, Object>> leaveWaitlist(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {
        AppUser caller = loggedInUserService.resolve(principal);
        boolean managesParking = permissionCheckService.hasAnyPermission(principal, MANAGE_PARKING);
        return ResponseEntity.ok(operationsService.leaveWaitlist(caller, managesParking, id));
    }

    // ── Slot swaps ────────────────────────────────────────────────────────────

    @GetMapping("/swaps")
    public ResponseEntity<List<Map<String, Object>>> getSwapRequests(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(operationsService.getSwapRequests(caller.getCommunity().getId()));
    }

    @PostMapping("/swaps")
    public ResponseEntity<Map<String, Object>> requestSwap(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        AppUser caller = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(operationsService.requestSwap(caller, body));
    }

    @PostMapping("/swaps/{id}/respond")
    public ResponseEntity<Map<String, Object>> respondToSwap(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id, @RequestBody Map<String, Object> body) {
        AppUser caller = loggedInUserService.resolve(principal);
        boolean managesParking = permissionCheckService.hasAnyPermission(principal, MANAGE_PARKING);
        return ResponseEntity.ok(operationsService.respondToSwap(caller, managesParking, id, body));
    }
}
