package com.manacommunity.api.hrm.controller;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Where mobile attendance punches are accepted for this society. */
@RestController
@RequestMapping("/api/v1/hr/attendance/zone")
@RequiredArgsConstructor
public class AttendanceZoneController {

    private final CommunityRepository communities;
    private final LoggedInUserService loggedInUserService;

    public record Zone(Double latitude, Double longitude, Integer radiusMeters) {
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public Zone get(@AuthenticationPrincipal UserPrincipal principal) {
        Community community = communityOf(loggedInUserService.resolve(principal));
        return new Zone(community.getLatitude(), community.getLongitude(), community.getAttendanceRadiusMeters());
    }

    /** Sets the zone; a blank radius lets punches in from anywhere again. */
    @PutMapping
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    public Zone set(@RequestBody Zone zone, @AuthenticationPrincipal UserPrincipal principal) {
        Community community = communityOf(loggedInUserService.resolve(principal));
        if (zone.radiusMeters() != null) {
            if (zone.radiusMeters() < 50 || zone.radiusMeters() > 5000) {
                throw new InvalidInputException("The zone must be between 50 m and 5,000 m wide.");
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

    private static Community communityOf(AppUser user) {
        if (user.getCommunity() == null) {
            throw new InvalidInputException("You are not linked to a community");
        }
        return user.getCommunity();
    }
}
