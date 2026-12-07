package com.manacommunity.api.parking.controller;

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

/** How many parking slots one flat may hold. */
@RestController
@RequestMapping("/api/parking/limit")
@RequiredArgsConstructor
public class ParkingLimitController {

    private final CommunityRepository communities;
    private final LoggedInUserService loggedInUserService;

    public record Limit(Integer perFlat) {
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public Limit get(@AuthenticationPrincipal UserPrincipal principal) {
        return new Limit(communityOf(loggedInUserService.resolve(principal)).getParkingLimitPerFlat());
    }

    /** Blank removes the limit. A lower limit does not take slots away from flats that already hold more. */
    @PutMapping
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','COMMUNITY_ADMIN','SUPER_ADMIN')")
    public Limit set(@RequestBody Limit request, @AuthenticationPrincipal UserPrincipal principal) {
        if (request.perFlat() != null && (request.perFlat() < 1 || request.perFlat() > 20)) {
            throw new InvalidInputException("A flat may hold between 1 and 20 parking slots.");
        }
        Community community = communityOf(loggedInUserService.resolve(principal));
        community.setParkingLimitPerFlat(request.perFlat());
        communities.save(community);
        return new Limit(community.getParkingLimitPerFlat());
    }

    private static Community communityOf(AppUser user) {
        if (user.getCommunity() == null) {
            throw new InvalidInputException("You are not linked to a community");
        }
        return user.getCommunity();
    }
}
