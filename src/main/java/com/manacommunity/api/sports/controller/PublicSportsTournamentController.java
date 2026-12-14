package com.manacommunity.api.sports.controller;

import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.dto.PublicTournamentDtos.*;
import com.manacommunity.api.sports.service.PublicSportsTournamentService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_SPORTS_MAIN;

@RestController
@RequiredArgsConstructor
public class PublicSportsTournamentController {

    private final PublicSportsTournamentService publicTournamentService;
    private final PermissionCheckService permissionCheckService;

    @GetMapping("/api/sports/public/tournaments/{tournamentId}")
    public ResponseEntity<PublicTournamentMicrositeResponse> getPublicMicrosite(
            @PathVariable Long tournamentId) {
        return ResponseEntity.ok(publicTournamentService.getMicrosite(tournamentId));
    }

    @GetMapping("/api/sports/public/matches/{matchId}")
    public ResponseEntity<PublicMatchDetailResponse> getPublicMatch(
            @PathVariable Long matchId) {
        return ResponseEntity.ok(publicTournamentService.getPublicMatch(matchId));
    }

    @PutMapping("/api/sports/tournaments/{tournamentId}/prizes")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PrizeBreakdownDto> updateTournamentPrizes(
            @PathVariable Long tournamentId,
            @RequestBody UpdateTournamentPrizesRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        return ResponseEntity.ok(publicTournamentService.updateTournamentPrizes(tournamentId, request));
    }
}
