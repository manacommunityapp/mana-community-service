package com.manacommunity.api.fresh.city.controller;

import com.manacommunity.api.fresh.city.dto.CityDto;
import com.manacommunity.api.fresh.city.dto.ServiceZoneDto;
import com.manacommunity.api.fresh.city.dto.ServiceabilityResolutionDto;
import com.manacommunity.api.fresh.city.service.FreshCityService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/fresh")
@RequiredArgsConstructor
public class FreshCityController {

    private final FreshCityService cityService;

    @GetMapping("/cities")
    public ResponseEntity<List<CityDto>> getActiveCities() {
        return ResponseEntity.ok(cityService.getAllActiveCities());
    }

    @GetMapping("/service-zones")
    public ResponseEntity<List<ServiceZoneDto>> getServiceZones(
            @RequestParam(required = false) Long cityId) {
        if (cityId != null) {
            return ResponseEntity.ok(cityService.getServiceZonesByCity(cityId));
        }
        return ResponseEntity.ok(cityService.getAllActiveCities().stream()
                .flatMap(c -> c.getServiceZones().stream())
                .toList());
    }

    @GetMapping("/serviceability")
    public ResponseEntity<ServiceabilityResolutionDto> resolveServiceability(
            @RequestParam(required = false) String postalCode,
            @RequestParam(required = false) Long communityId,
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng) {
        return ResponseEntity.ok(cityService.resolveServiceability(postalCode, communityId, lat, lng));
    }

    @GetMapping("/service-zones/{zoneId}/sectors")
    public ResponseEntity<?> getSectorsByZone(@PathVariable Long zoneId) {
        return ResponseEntity.ok(cityService.getSectorsByZone(zoneId));
    }

    @PostMapping("/cities/launch")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<CityDto> launchNewCity(@RequestBody java.util.Map<String, Object> body) {
        return ResponseEntity.ok(cityService.launchNewCity(
                (String) body.get("code"),
                (String) body.get("name"),
                (String) body.get("state"),
                (String) body.get("operatingHours"),
                body.get("defaultCutoffTime") != null ? java.time.LocalTime.parse(body.get("defaultCutoffTime").toString()) : null,
                (String) body.get("allowedPaymentMethods"),
                (String) body.get("initialZoneName"),
                (String) body.get("initialZoneCode"),
                (String) body.get("polygon"),
                (String) body.get("initialSectorName"),
                (String) body.get("darkStoreName")
        ));
    }

    @PostMapping("/vendors/{vendorId}/service-zones")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN') or @freshSecurity.isVendorStaff(#principal, #vendorId)")
    public ResponseEntity<Void> assignVendorZones(
            @PathVariable Long vendorId,
            @RequestBody List<Long> serviceZoneIds,
            @org.springframework.security.core.annotation.AuthenticationPrincipal
            com.manacommunity.api.user.security.UserPrincipal principal) {
        cityService.assignVendorServiceZones(vendorId, serviceZoneIds);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/locations")
    public ResponseEntity<List<java.util.Map<String, Object>>> getFulfilmentLocations(
            @RequestParam(required = false) Long cityId) {
        return ResponseEntity.ok(cityService.getFulfilmentLocations(cityId));
    }

    @PostMapping("/locations")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<java.util.Map<String, Object>> createFulfilmentLocation(
            @RequestBody java.util.Map<String, Object> body) {
        Long cityId = Long.valueOf(body.get("cityId").toString());
        Long zoneId = body.get("zoneId") != null ? Long.valueOf(body.get("zoneId").toString()) : null;
        Double lat = body.get("latitude") != null ? Double.valueOf(body.get("latitude").toString()) : null;
        Double lng = body.get("longitude") != null ? Double.valueOf(body.get("longitude").toString()) : null;
        return ResponseEntity.ok(cityService.createFulfilmentLocation(
                cityId,
                zoneId,
                (String) body.get("name"),
                (String) body.get("locationType"),
                (String) body.get("addressLine1"),
                (String) body.get("postalCode"),
                lat,
                lng,
                (String) body.get("contactPerson"),
                (String) body.get("contactPhone")
        ));
    }

    @PostMapping("/service-zones/{zoneId}/postal-codes")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    public ResponseEntity<java.util.Map<String, Object>> addPostalCodesToZone(
            @PathVariable Long zoneId,
            @RequestBody List<String> postalCodes) {
        return ResponseEntity.ok(java.util.Map.of(
                "zoneId", zoneId,
                "addedPostalCodes", cityService.addPostalCodesToZone(zoneId, postalCodes)
        ));
    }
}
