package com.manacommunity.api.sportsops.controller;

import com.manacommunity.api.sportsops.entity.TournamentSponsor;
import com.manacommunity.api.sportsops.service.SponsorService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/sports-ops/sponsors")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class SponsorController {
    private final SponsorService service;

    @GetMapping
    public List<TournamentSponsor> getForTournament(@RequestParam(required = false) Long tournamentId,
                                                    @AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        if (tournamentId == null) {
            return service.getForCommunity(actor.getCommunityId());
        }
        return service.getForTournament(actor.getCommunityId(), tournamentId);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','FACILITY_MANAGER','SPORTS_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<TournamentSponsor> add(
            @RequestBody TournamentSponsor sponsor,
            @AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        sponsor.setCommunityId(actor.getCommunityId());
        return ResponseEntity.status(201).body(service.add(sponsor));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','SOCIETY_ADMIN','FACILITY_MANAGER','SPORTS_ADMIN','SUPER_ADMIN')")
    public TournamentSponsor updateStatus(@PathVariable Long id,
                                          @RequestBody Map<String, String> body,
                                          @AuthenticationPrincipal UserPrincipal principal) {
        UserPrincipal actor = requirePrincipal(principal);
        return service.updateStatus(actor.getCommunityId(), id, body.get("status"));
    }

    private UserPrincipal requirePrincipal(UserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw new AccessDeniedException("Authentication required");
        }
        return principal;
    }
}
