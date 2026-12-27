package com.manacommunity.api.mobile.schoolbus;

import com.manacommunity.api.rbac.service.ErpTenantGuard;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Mobile-facing School Bus tracking API.
 */
@RestController
@RequestMapping({"/api/school-bus", "/api/mobility/school-bus"})
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
// Responses read the child's parent and bus after loading; open-in-view is off, so keep a session per request.
@org.springframework.transaction.annotation.Transactional
public class SchoolBusController {

    private final SchoolBusRepository busRepo;
    private final RegisteredChildRepository childRepo;
    private final BusTripLogRepository tripRepo;
    private final SchoolBusGeofenceConfigRepository geofenceRepo;
    private final LoggedInUserService loggedInUserService;

    /** GET /api/school-bus/my-children */
    @GetMapping("/my-children")
    public ResponseEntity<List<Map<String, Object>>> getMyChildren(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<Map<String, Object>> children = childRepo.findByUserIdAndActiveTrue(user.getId())
                .stream().map(this::toChildResponse).collect(Collectors.toList());
        return ResponseEntity.ok(children);
    }

    /** GET /api/school-bus and /api/school-bus/buses */
    @GetMapping({"", "/buses"})
    public ResponseEntity<List<Map<String, Object>>> getBuses(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String schoolName) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = resolveCommunityId(user);
        List<SchoolBus> buses = schoolName != null && !schoolName.isBlank()
                ? busRepo.findByCommunityIdAndSchoolNameContainingIgnoreCase(communityId, schoolName)
                : busRepo.findByCommunityIdOrderBySchoolName(communityId);
        return ResponseEntity.ok(buses.stream().map(this::toBusResponse).collect(Collectors.toList()));
    }

    /** GET /api/school-bus/buses/{busId} */
    @GetMapping("/buses/{busId}")
    public ResponseEntity<Map<String, Object>> getBus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long busId) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = resolveCommunityId(user);
        SchoolBus bus = busRepo.findById(busId)
                .orElseThrow(() -> new ResourceNotFoundException("SchoolBus", busId));
        if (bus.getCommunity() == null || !communityId.equals(bus.getCommunity().getId())) {
            throw new UnauthorizedActionException("You cannot view a bus in another community.");
        }
        return ResponseEntity.ok(toBusResponse(bus));
    }

    /** GET /api/school-bus/buses/{busId}/location */
    @GetMapping("/buses/{busId}/location")
    public ResponseEntity<Map<String, Object>> getBusLocation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long busId) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = resolveCommunityId(user);
        SchoolBus bus = busRepo.findById(busId)
                .orElseThrow(() -> new ResourceNotFoundException("SchoolBus", busId));
        if (bus.getCommunity() == null || !communityId.equals(bus.getCommunity().getId())) {
            throw new UnauthorizedActionException("You cannot view a bus in another community.");
        }
        if (bus.getCurrentLat() == null || bus.getCurrentLng() == null) {
            return ResponseEntity.notFound().build();
        }
        Map<String, Object> location = new LinkedHashMap<>();
        location.put("lat",       bus.getCurrentLat());
        location.put("lng",       bus.getCurrentLng());
        location.put("updatedAt", bus.getLocationUpdatedAt() != null ? bus.getLocationUpdatedAt().toString() : null);
        return ResponseEntity.ok(location);
    }

    /** POST /api/school-bus/register-child */
    @PostMapping("/register-child")
    public ResponseEntity<Map<String, Object>> registerChild(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody Map<String, Object> body) {
        AppUser user = loggedInUserService.resolve(principal);
        Community community = user.getCommunity();
        if (community == null) return ResponseEntity.badRequest().build();

        SchoolBus bus = null;
        Object busIdObj = body.get("busId");
        if (busIdObj != null) {
            Long busId = Long.parseLong(busIdObj.toString());
            bus = busRepo.findById(busId)
                    .filter(b -> b.getCommunity() != null && community.getId().equals(b.getCommunity().getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("SchoolBus", busId));
        }

        RegisteredChild child = RegisteredChild.builder()
                .community(community)
                .user(user)
                .bus(bus)
                .name(String.valueOf(body.getOrDefault("name", "")))
                .grade(String.valueOf(body.getOrDefault("grade", "")))
                .schoolName(String.valueOf(body.getOrDefault("schoolName", "")))
                .stopName(body.get("stopName") != null ? String.valueOf(body.get("stopName")) : null)
                .active(true)
                .build();

        child = childRepo.save(child);
        return ResponseEntity.status(HttpStatus.CREATED).body(toChildResponse(child));
    }

    /** GET /api/school-bus/children/{childId}/trips */
    @GetMapping("/children/{childId}/trips")
    public ResponseEntity<List<Map<String, Object>>> getTripHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long childId) {
        AppUser user = loggedInUserService.resolve(principal);
        RegisteredChild child = childRepo.findById(childId)
                .orElseThrow(() -> new ResourceNotFoundException("RegisteredChild", childId));
        if (!child.getUser().getId().equals(user.getId())) {
            throw new UnauthorizedActionException("You do not own this child registration.");
        }
        List<Map<String, Object>> trips = tripRepo.findByChildIdOrderByTripDateDescCreatedAtDesc(childId)
                .stream().map(t -> toTripResponse(t)).collect(Collectors.toList());
        return ResponseEntity.ok(trips);
    }

    /** GET /api/school-bus/children/{childId}/trips/today */
    @GetMapping("/children/{childId}/trips/today")
    public ResponseEntity<Map<String, Object>> getTodayTrip(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long childId) {
        AppUser user = loggedInUserService.resolve(principal);
        RegisteredChild child = childRepo.findById(childId)
                .orElseThrow(() -> new ResourceNotFoundException("RegisteredChild", childId));
        if (!child.getUser().getId().equals(user.getId())) {
            throw new UnauthorizedActionException("You do not own this child registration.");
        }
        return tripRepo.findFirstByChildIdAndTripDateOrderByCreatedAtDesc(childId, LocalDate.now())
                .map(t -> ResponseEntity.ok(toTripResponse(t)))
                .orElse(ResponseEntity.notFound().build());
    }

    /** GET /api/mobility/school-bus/routes */
    @GetMapping("/routes")
    public ResponseEntity<List<Map<String, Object>>> getRoutes(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String schoolName) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = resolveCommunityId(user);
        List<SchoolBus> buses = schoolName != null && !schoolName.isBlank()
                ? busRepo.findByCommunityIdAndSchoolNameContainingIgnoreCase(communityId, schoolName)
                : busRepo.findByCommunityIdOrderBySchoolName(communityId);
        return ResponseEntity.ok(buses.stream().map(this::toRouteResponse).collect(Collectors.toList()));
    }

    /** GET /api/mobility/school-bus/routes/{routeId} */
    @GetMapping("/routes/{routeId}")
    public ResponseEntity<Map<String, Object>> getRoute(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long routeId) {
        AppUser user = loggedInUserService.resolve(principal);
        SchoolBus bus = requireCommunityBus(user, routeId);
        return ResponseEntity.ok(toRouteResponse(bus));
    }

    /** GET /api/mobility/school-bus/routes/{routeId}/passengers */
    @GetMapping("/routes/{routeId}/passengers")
    public ResponseEntity<List<Map<String, Object>>> getRoutePassengers(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long routeId) {
        AppUser user = loggedInUserService.resolve(principal);
        SchoolBus bus = requireCommunityBus(user, routeId);
        // Children's names, stops and parents' phones: society staff or this bus's own crew only.
        if (!ErpTenantGuard.isCommunityStaff(principal) && !SchoolBusCrewService.isCrew(bus, user)) {
            throw new UnauthorizedActionException("Only society staff or this bus's crew can see its passengers.");
        }
        List<Map<String, Object>> passengers = childRepo.findByBusIdAndActiveTrue(bus.getId())
                .stream()
                .map(c -> toPassengerResponse(c, bus.getId()))
                .collect(Collectors.toList());
        return ResponseEntity.ok(passengers);
    }

    /** GET /api/mobility/school-bus/routes/{routeId}/geofence */
    @GetMapping("/routes/{routeId}/geofence")
    public ResponseEntity<Map<String, Object>> getRouteGeofenceConfig(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long routeId) {
        AppUser user = loggedInUserService.resolve(principal);
        SchoolBus bus = requireCommunityBus(user, routeId);
        return ResponseEntity.ok(geofenceRepo.findByBusIdAndUserId(bus.getId(), user.getId())
                .map(this::toGeofenceResponse)
                .orElseGet(() -> defaultGeofenceResponse()));
    }

    /** PUT /api/mobility/school-bus/routes/{routeId}/geofence */
    @PutMapping("/routes/{routeId}/geofence")
    public ResponseEntity<Map<String, Object>> updateRouteGeofenceConfig(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long routeId,
            @RequestBody GeofenceConfigRequest body) {
        AppUser user = loggedInUserService.resolve(principal);
        SchoolBus bus = requireCommunityBus(user, routeId);
        int proximity = body.proximityMeters() != null ? body.proximityMeters() : 500;
        if (proximity < 50 || proximity > 50_000) {
            throw new IllegalArgumentException("proximityMeters must be between 50 and 50000");
        }
        SchoolBusGeofenceConfig cfg = geofenceRepo.findByBusIdAndUserId(bus.getId(), user.getId())
                .orElseGet(() -> SchoolBusGeofenceConfig.builder()
                        .community(bus.getCommunity())
                        .bus(bus)
                        .user(user)
                        .build());
        cfg.setProximityMeters(proximity);
        cfg.setNotifyOnSchoolDeparture(Boolean.TRUE.equals(body.notifyOnSchoolDeparture()));
        cfg.setNotifyOnGateArrival(Boolean.TRUE.equals(body.notifyOnGateArrival()));
        cfg.setSmsNotifications(Boolean.TRUE.equals(body.smsNotifications()));
        cfg.setPushNotifications(Boolean.TRUE.equals(body.pushNotifications()));
        return ResponseEntity.ok(toGeofenceResponse(geofenceRepo.save(cfg)));
    }

    private SchoolBus requireCommunityBus(AppUser user, Long busId) {
        Long communityId = resolveCommunityId(user);
        SchoolBus bus = busRepo.findById(busId)
                .orElseThrow(() -> new ResourceNotFoundException("SchoolBus", busId));
        if (bus.getCommunity() == null || !communityId.equals(bus.getCommunity().getId())) {
            throw new UnauthorizedActionException("You cannot view or modify a bus in another community.");
        }
        return bus;
    }

    private Map<String, Object> toRouteResponse(SchoolBus b) {
        int occupancy = childRepo.findByBusIdAndActiveTrue(b.getId()).size();
        Map<String, Object> coords = new LinkedHashMap<>();
        coords.put("lat", b.getCurrentLat() != null ? b.getCurrentLat().doubleValue() : 0.0);
        coords.put("lng", b.getCurrentLng() != null ? b.getCurrentLng().doubleValue() : 0.0);
        coords.put("progressPercent", b.getProgressPercent() != null ? b.getProgressPercent() : 0);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", b.getId());
        m.put("routeNumber", b.getRouteNumber() != null ? b.getRouteNumber() : "SB-" + String.format("%02d", b.getId()));
        m.put("routeName", b.getRouteName());
        m.put("schoolName", b.getSchoolName());
        m.put("driverName", b.getDriverName());
        m.put("driverPhone", b.getDriverPhone() != null ? b.getDriverPhone() : "");
        m.put("attendantName", b.getAttendantName() != null ? b.getAttendantName() : "");
        m.put("attendantPhone", b.getAttendantPhone() != null ? b.getAttendantPhone() : "");
        m.put("busNumber", b.getBusNumber());
        m.put("capacity", b.getCapacity() != null ? b.getCapacity() : 36);
        m.put("occupancy", occupancy);
        m.put("status", normalizeRouteStatus(b.getStatus()));
        m.put("etaMinutes", b.getEtaMinutes() != null ? b.getEtaMinutes() : 0);
        m.put("speedKmph", b.getSpeedKmph() != null ? b.getSpeedKmph() : 0);
        m.put("currentStop", b.getCurrentStop() != null ? b.getCurrentStop() : "");
        m.put("nextStop", b.getNextStop() != null ? b.getNextStop() : "");
        m.put("morningPickupTime", b.getMorningPickupTime() != null ? b.getMorningPickupTime() : "07:15 AM");
        m.put("afternoonDropTime", b.getAfternoonDropTime() != null ? b.getAfternoonDropTime() : "03:45 PM");
        m.put("liveCoordinates", coords);
        return m;
    }

    private String normalizeRouteStatus(String raw) {
        if (raw == null) return "IDLE";
        return switch (raw.toUpperCase(Locale.ROOT)) {
            case "EN_ROUTE", "EN_ROUTE_HOME", "EN_ROUTE_SCHOOL", "ACTIVE" -> "ON_TIME";
            case "ON_TIME", "DELAYED", "AT_GATE", "COMPLETED", "IDLE" -> raw.toUpperCase(Locale.ROOT);
            default -> "IDLE";
        };
    }

    private Map<String, Object> toPassengerResponse(RegisteredChild c, Long routeId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("routeId", routeId);
        m.put("studentName", c.getName());
        m.put("gradeClass", c.getGrade());
        m.put("parentName", c.getUser() != null && c.getUser().getFullName() != null ? c.getUser().getFullName() : "");
        m.put("parentPhone", c.getUser() != null && c.getUser().getPhone() != null ? c.getUser().getPhone() : "");
        m.put("unitNumber", c.getUser() != null && c.getUser().getFlatNo() != null ? c.getUser().getFlatNo() : "");
        m.put("stopName", c.getStopName() != null ? c.getStopName() : "");
        m.put("rfidCardNumber", c.getRfidCardNumber() != null ? c.getRfidCardNumber() : "RFID-" + c.getId());
        m.put("boardingStatus", c.getBoardingStatus() != null ? c.getBoardingStatus() : "EXPECTED");
        m.put("lastScanTimestamp", c.getLastScanTimestamp());
        m.put("temperature", c.getTemperature());
        return m;
    }

    private Map<String, Object> toGeofenceResponse(SchoolBusGeofenceConfig c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("proximityMeters", c.getProximityMeters());
        m.put("notifyOnSchoolDeparture", c.isNotifyOnSchoolDeparture());
        m.put("notifyOnGateArrival", c.isNotifyOnGateArrival());
        m.put("smsNotifications", c.isSmsNotifications());
        m.put("pushNotifications", c.isPushNotifications());
        return m;
    }

    private Map<String, Object> defaultGeofenceResponse() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("proximityMeters", 500);
        m.put("notifyOnSchoolDeparture", true);
        m.put("notifyOnGateArrival", true);
        m.put("smsNotifications", false);
        m.put("pushNotifications", true);
        return m;
    }

    public record GeofenceConfigRequest(
            Integer proximityMeters,
            Boolean notifyOnSchoolDeparture,
            Boolean notifyOnGateArrival,
            Boolean smsNotifications,
            Boolean pushNotifications
    ) {}

    private Long resolveCommunityId(AppUser user) {
        if (user.getCommunity() == null) {
            throw new UnauthorizedActionException("You are not associated with any community.");
        }
        return user.getCommunity().getId();
    }

    private Map<String, Object> toChildResponse(RegisteredChild c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id",         c.getId());
        m.put("name",       c.getName());
        m.put("grade",      c.getGrade());
        m.put("schoolName", c.getSchoolName());
        m.put("stopName",   c.getStopName());
        m.put("photo",      c.getPhotoUrl());
        m.put("busId",      c.getBus() != null ? c.getBus().getId() : null);
        m.put("busNumber",  c.getBus() != null ? c.getBus().getBusNumber() : null);
        return m;
    }

    private Map<String, Object> toBusResponse(SchoolBus b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id",             b.getId());
        m.put("busNumber",      b.getBusNumber());
        m.put("driverName",     b.getDriverName());
        m.put("driverPhone",    b.getDriverPhone());
        m.put("attendantName",  b.getAttendantName());
        m.put("attendantPhone", b.getAttendantPhone());
        m.put("schoolName",     b.getSchoolName());
        m.put("routeName",      b.getRouteName());
        m.put("status",         b.getStatus());
        m.put("stops",          List.of());
        return m;
    }

    private Map<String, Object> toTripResponse(BusTripLog t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id",            t.getId());
        m.put("busId",         t.getBus().getId());
        m.put("direction",     t.getDirection());
        m.put("date",          t.getTripDate().toString());
        m.put("departureTime", t.getDepartureTime());
        m.put("arrivalTime",   t.getArrivalTime());
        m.put("childPickedUp", t.isChildPickedUp());
        m.put("pickedUpAt",    t.getPickedUpAt());
        m.put("droppedOffAt",  t.getDroppedOffAt());
        m.put("notes",         t.getNotes());
        return m;
    }
}
