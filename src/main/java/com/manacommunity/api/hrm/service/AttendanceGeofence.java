package com.manacommunity.api.hrm.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.hrm.entity.HrAttendanceZone;
import com.manacommunity.api.hrm.repository.HrAttendanceZoneRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Enforces circular and custom polygon geofence boundaries on mobile attendance punches
 * when the society has configured attendance zones.
 */
@Component
public class AttendanceGeofence {

    /** Punches from fixed devices at the gate carry no phone location, so only these sources are checked. */
    private static final Set<String> PHONE_SOURCES = Set.of("SELFIE", "GPS", "MOBILE");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CommunityRepository communities;
    private final HrAttendanceZoneRepository zones;

    public AttendanceGeofence(CommunityRepository communities) {
        this(communities, null);
    }

    @Autowired
    public AttendanceGeofence(
            CommunityRepository communities,
            @Autowired(required = false) HrAttendanceZoneRepository zones) {
        this.communities = communities;
        this.zones = zones;
    }

    /** Throws when the punch is outside every configured zone, or lacks coordinates when a zone is active. */
    public void require(Long communityId, String source, Double latitude, Double longitude) {
        if (communityId == null || source == null || !PHONE_SOURCES.contains(source.trim().toUpperCase())) {
            return;
        }

        List<HrAttendanceZone> customZones = zones != null
                ? zones.findByCommunityIdAndIsActiveTrue(communityId)
                : List.of();

        if (!customZones.isEmpty()) {
            if (latitude == null || longitude == null) {
                throw new IllegalStateException("Turn on location to punch in: this society requires a verified worksite zone");
            }
            for (HrAttendanceZone z : customZones) {
                if ("POLYGON".equalsIgnoreCase(z.getZoneType()) && isInsidePolygon(z.getPolygonVerticesJson(), latitude, longitude)) {
                    return;
                }
                if (!"POLYGON".equalsIgnoreCase(z.getZoneType())
                        && z.getLatitude() != null && z.getLongitude() != null && z.getRadiusMeters() != null
                        && metres(z.getLatitude(), z.getLongitude(), latitude, longitude) <= z.getRadiusMeters()) {
                    return;
                }
            }
            throw new IllegalStateException("You are outside all configured attendance geofence zones for this site");
        }

        Community community = communities.findById(communityId).orElse(null);
        if (community == null || community.getAttendanceRadiusMeters() == null
                || community.getLatitude() == null || community.getLongitude() == null) {
            return;
        }
        if (latitude == null || longitude == null) {
            throw new IllegalStateException("Turn on location to punch in: this society only accepts punches on its grounds");
        }
        double metres = metres(community.getLatitude(), community.getLongitude(), latitude, longitude);
        if (metres > community.getAttendanceRadiusMeters()) {
            throw new IllegalStateException("You are about " + Math.round(metres) + " m from the society; punches are accepted within "
                    + community.getAttendanceRadiusMeters() + " m");
        }
    }

    /** Ray-casting point-in-polygon check for [[lat, lng], ...] JSON coordinates. */
    public static boolean isInsidePolygon(String verticesJson, double lat, double lng) {
        if (verticesJson == null || verticesJson.isBlank()) return false;
        try {
            List<List<Double>> poly = MAPPER.readValue(verticesJson, new TypeReference<>() {});
            return containsPoint(poly, lat, lng);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean containsPoint(List<List<Double>> poly, double lat, double lng) {
        if (poly == null || poly.size() < 3) return false;
        boolean inside = false;
        int n = poly.size();
        for (int i = 0, j = n - 1; i < n; j = i++) {
            List<Double> pi = poly.get(i);
            List<Double> pj = poly.get(j);
            if (pi == null || pj == null || pi.size() < 2 || pj.size() < 2) continue;
            double yi = pi.get(0), xi = pi.get(1);
            double yj = pj.get(0), xj = pj.get(1);
            boolean intersect = ((yi > lat) != (yj > lat))
                    && (lng < (xj - xi) * (lat - yi) / ((yj - yi) == 0 ? 1e-12 : (yj - yi)) + xi);
            if (intersect) inside = !inside;
        }
        return inside;
    }

    /** Great-circle distance in metres (haversine). */
    public static double metres(double lat1, double lon1, double lat2, double lon2) {
        double earth = 6_371_000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return earth * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
