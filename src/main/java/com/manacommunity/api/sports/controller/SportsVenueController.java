package com.manacommunity.api.sports.controller;

import static com.manacommunity.api.constants.PermissionConstants.*;

import com.manacommunity.api.constants.permissions.AdminPermissions;
import com.manacommunity.api.sports.dto.VenueRequest;
import com.manacommunity.api.sports.dto.VenueResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.sports.model.SportsVenue;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.service.SportsVenueService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping("/api/venues")
@RequiredArgsConstructor
public class SportsVenueController {

    private final SportsVenueService venueService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<List<VenueResponse>> getVenues(
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        boolean isSuperAdmin = loggedInUser.hasRole(ROLE_SUPER_ADMIN);
        Long targetCommunityId = communityId;
        if (!isSuperAdmin) {
            targetCommunityId = loggedInUser.getCommunity() != null ? loggedInUser.getCommunity().getId() : null;
            if (targetCommunityId == null) {
                return ResponseEntity.ok(java.util.Collections.emptyList());
            }
        }
        if (targetCommunityId == null) {
            return ResponseEntity.ok(venueService.getAllVenues());
        }
        return ResponseEntity.ok(venueService.getVenuesByCommunityId(targetCommunityId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Transactional(readOnly = true)
    public ResponseEntity<VenueResponse> getVenueById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        SportsVenue existing = venueService.getVenueById(id);
        assertVenueAccessible(existing, loggedInUser);
        return ResponseEntity.ok(venueService.getVenueResponseById(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','SPORTS_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<VenueResponse> createVenue(
            @Valid @RequestBody VenueRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = principal.getCommunityId();
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        Long targetCommunityId = communityId;
        if (!loggedInUser.hasRole(ROLE_SUPER_ADMIN)) {
            targetCommunityId = loggedInUser.getCommunity() != null ? loggedInUser.getCommunity().getId() : null;
        }
        return ResponseEntity.ok(venueService.createVenue(targetCommunityId, request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','SPORTS_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<VenueResponse> updateVenue(
            @PathVariable Long id,
            @Valid @RequestBody VenueRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser loggedInUser = loggedInUserService.resolve(principal);

        SportsVenue existing = venueService.getVenueById(id);
        assertVenueAccessible(existing, loggedInUser);
        boolean timingChanged = !Objects.equals(existing.getOpeningTime(), request.getOpeningTime())
                || !Objects.equals(existing.getClosingTime(), request.getClosingTime());
        if (timingChanged) {
            permissionCheckService.requireAnyPermission(principal, AdminPermissions.EDIT_VENUE_TIMING);
        }

        return ResponseEntity.ok(venueService.updateVenue(id, request));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','SPORTS_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<Void> deleteVenue(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        assertVenueAccessible(venueService.getVenueById(id), loggedInUser);
        venueService.deleteVenue(id);
        return ResponseEntity.noContent().build();
    }

    private void assertVenueAccessible(SportsVenue venue, AppUser user) {
        if (user.hasRole(ROLE_SUPER_ADMIN) || venue.getCommunity() == null) {
            return;
        }
        Long userCommunityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (userCommunityId == null || !userCommunityId.equals(venue.getCommunity().getId())) {
            throw new AccessDeniedException("Venue does not belong to caller community");
        }
    }
}
