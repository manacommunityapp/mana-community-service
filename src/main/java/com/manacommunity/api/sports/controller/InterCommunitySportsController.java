package com.manacommunity.api.sports.controller;

import com.manacommunity.api.sports.model.InterCommunityTournamentLink;
import com.manacommunity.api.sports.service.InterCommunitySportsService;
import com.manacommunity.api.sports.service.InterCommunitySportsService.FederatedTournamentSummary;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tournaments")
@RequiredArgsConstructor
public class InterCommunitySportsController {

    private final InterCommunitySportsService interCommunitySportsService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/federated")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<FederatedTournamentSummary>> getFederatedTournaments(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user != null && user.getCommunity() != null
                ? user.getCommunity().getId() : principal.getCommunityId();
        return ResponseEntity.ok(interCommunitySportsService.getFederatedTournaments(communityId));
    }

    @GetMapping("/{tournamentId}/federation")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<InterCommunityTournamentLink>> getTournamentFederationLinks(
            @PathVariable Long tournamentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user != null && user.getCommunity() != null
                ? user.getCommunity().getId() : principal.getCommunityId();
        return ResponseEntity.ok(interCommunitySportsService.getTournamentLinks(tournamentId, communityId));
    }

    @PostMapping("/{tournamentId}/federation/invite")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<InterCommunityTournamentLink> invitePartnerCommunity(
            @PathVariable Long tournamentId,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long hostCommunityId = user != null && user.getCommunity() != null
                ? user.getCommunity().getId() : principal.getCommunityId();
        Long partnerCommunityId = body.get("partnerCommunityId") != null
                ? Long.valueOf(body.get("partnerCommunityId").toString()) : null;
        return ResponseEntity.ok(interCommunitySportsService.invitePartnerCommunity(
                tournamentId, hostCommunityId, partnerCommunityId, user.getId()));
    }

    @PutMapping("/{tournamentId}/federation/respond")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<InterCommunityTournamentLink> respondToInvitation(
            @PathVariable Long tournamentId,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long partnerCommunityId = user != null && user.getCommunity() != null
                ? user.getCommunity().getId() : principal.getCommunityId();
        boolean accept = body.get("accept") == null || Boolean.parseBoolean(body.get("accept").toString());
        return ResponseEntity.ok(interCommunitySportsService.respondToInvitation(
                tournamentId, partnerCommunityId, accept, user.getId()));
    }
}
