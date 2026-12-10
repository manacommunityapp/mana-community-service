package com.manacommunity.api.hrm.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.hrm.entity.HrAttendanceZone;
import com.manacommunity.api.hrm.entity.HrOrganization;
import com.manacommunity.api.hrm.repository.HrAttendanceZoneRepository;
import com.manacommunity.api.hrm.repository.HrOrganizationRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Where mobile attendance punches are accepted for this society (circle + multi-site polygon zones). */
@RestController
@RequestMapping("/api/v1/hr/attendance/zone")
@RequiredArgsConstructor
public class AttendanceZoneController {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CommunityRepository communities;
    private final HrAttendanceZoneRepository zones;
    private final HrOrganizationRepository organizations;
    private final LoggedInUserService loggedInUserService;

    public record Zone(Double latitude, Double longitude, Integer radiusMeters) {
    }

    public record AttendanceZoneRequest(
            Long organizationId,
            String zoneName,
            String zoneType, // CIRCLE | POLYGON
            Double latitude,
            Double longitude,
            Integer radiusMeters,
            List<List<Double>> polygonVertices
    ) {
    }

    public record AttendanceZoneDto(
            Long id,
            Long organizationId,
            Long communityId,
            String zoneName,
            String zoneType,
            Double latitude,
            Double longitude,
            Integer radiusMeters,
            String polygonVerticesJson
    ) {
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public Zone get(@AuthenticationPrincipal UserPrincipal principal) {
        Community community = communityOf(loggedInUserService.resolve(principal));
        return new Zone(community.getLatitude(), community.getLongitude(), community.getAttendanceRadiusMeters());
    }

    /** Sets the default community circular zone; a blank radius lets punches in from anywhere again. */
    @PutMapping
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    public Zone set(@RequestBody Zone zone, @AuthenticationPrincipal UserPrincipal principal) {
        Community community = communityOf(loggedInUserService.resolve(principal));
        if (zone.radiusMeters() != null) {
            if (zone.radiusMeters() < 20 || zone.radiusMeters() > 5000) {
                throw new InvalidInputException("The zone must be between 20 m and 5,000 m wide.");
            }
            Double lat = zone.latitude() != null ? zone.latitude() : community.getLatitude();
            Double lon = zone.longitude() != null ? zone.longitude() : community.getLongitude();
            if (lat == null || lon == null || Math.abs(lat) > 90 || Math.abs(lon) > 180) {
                throw new InvalidInputException("Give the society's latitude and longitude.");
            }
            community.setLatitude(lat);
            community.setLongitude(lon);
        }
        community.setAttendanceRadiusMeters(zone.radiusMeters());
        communities.save(community);
        return new Zone(community.getLatitude(), community.getLongitude(), community.getAttendanceRadiusMeters());
    }

    @GetMapping("/zones")
    @PreAuthorize("isAuthenticated()")
    public List<AttendanceZoneDto> listZones(
            @RequestParam(required = false) Long orgId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Community community = communityOf(user);
        List<HrAttendanceZone> list = orgId != null
                ? zones.findByOrganizationIdAndIsActiveTrue(orgId).stream()
                        .filter(z -> community.getId().equals(z.getCommunityId()))
                        .toList()
                : zones.findByCommunityIdAndIsActiveTrue(community.getId());
        return list.stream().map(AttendanceZoneController::toDto).toList();
    }

    @PostMapping("/zones")
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN','HR_ADMIN','ESTATE_MANAGER')")
    public AttendanceZoneDto createZone(
            @RequestBody AttendanceZoneRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Community community = communityOf(user);
        if (req.zoneName() == null || req.zoneName().isBlank()) {
            throw new InvalidInputException("Zone name is required.");
        }
        Long orgId = req.organizationId() != null ? req.organizationId() : 1L;
        if (req.organizationId() != null) {
            HrOrganization org = organizations.findById(req.organizationId()).orElse(null);
            if (org != null && org.getCommunityId() != null && !community.getId().equals(org.getCommunityId())) {
                throw new AccessDeniedException("Organization does not belong to your community.");
            }
        }
        String type = "POLYGON".equalsIgnoreCase(req.zoneType()) ? "POLYGON" : "CIRCLE";
        String polyJson = null;
        if ("POLYGON".equals(type)) {
            if (req.polygonVertices() == null || req.polygonVertices().size() < 3) {
                throw new InvalidInputException("Polygon geofence requires at least 3 [lat, lng] vertices.");
            }
            try {
                polyJson = MAPPER.writeValueAsString(req.polygonVertices());
            } catch (Exception e) {
                throw new InvalidInputException("Invalid polygon coordinates.");
            }
        } else {
            if (req.latitude() == null || req.longitude() == null || req.radiusMeters() == null
                    || req.radiusMeters() < 20 || req.radiusMeters() > 5000) {
                throw new InvalidInputException("Circle zone requires valid coordinates and radius (20 m - 5,000 m).");
            }
        }

        HrAttendanceZone saved = zones.save(HrAttendanceZone.builder()
                .organizationId(orgId)
                .communityId(community.getId())
                .zoneName(req.zoneName().trim())
                .zoneType(type)
                .latitude(req.latitude())
                .longitude(req.longitude())
                .radiusMeters(req.radiusMeters())
                .polygonVerticesJson(polyJson)
                .isActive(true)
                .build());
        return toDto(saved);
    }

    @DeleteMapping("/zones/{zoneId}")
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN','HR_ADMIN','ESTATE_MANAGER')")
    public void deleteZone(
            @PathVariable Long zoneId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Community community = communityOf(user);
        HrAttendanceZone zone = zones.findById(zoneId)
                .filter(z -> community.getId().equals(z.getCommunityId()))
                .orElseThrow(() -> new InvalidInputException("Geofence zone not found."));
        zone.setIsActive(false);
        zones.save(zone);
    }

    private static AttendanceZoneDto toDto(HrAttendanceZone z) {
        return new AttendanceZoneDto(z.getId(), z.getOrganizationId(), z.getCommunityId(),
                z.getZoneName(), z.getZoneType(), z.getLatitude(), z.getLongitude(),
                z.getRadiusMeters(), z.getPolygonVerticesJson());
    }

    private static Community communityOf(AppUser user) {
        if (user.getCommunity() == null) {
            throw new InvalidInputException("You are not linked to a community");
        }
        return user.getCommunity();
    }
}
