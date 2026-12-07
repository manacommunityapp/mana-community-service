package com.manacommunity.api.hrm.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Set;

/** Keeps mobile attendance punches to the society's own grounds, when the society has set a zone. */
@Component
@RequiredArgsConstructor
public class AttendanceGeofence {

    /** Punches from fixed devices at the gate carry no phone location, so only these sources are checked. */
    private static final Set<String> PHONE_SOURCES = Set.of("SELFIE", "GPS", "MOBILE");

    private final CommunityRepository communities;

    /** Throws when the punch is outside the zone, or has no location while a zone is set. */
    public void require(Long communityId, String source, Double latitude, Double longitude) {
        if (communityId == null || source == null || !PHONE_SOURCES.contains(source.trim().toUpperCase())) {
            return;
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
