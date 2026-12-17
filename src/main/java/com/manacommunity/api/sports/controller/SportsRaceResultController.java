package com.manacommunity.api.sports.controller;

import com.manacommunity.api.sports.dto.SportsRaceResultRequest;
import com.manacommunity.api.sports.dto.SportsRaceResultResponse;
import com.manacommunity.api.sports.scheduler.SportsRaceResultService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/tournament/match/race")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class SportsRaceResultController {

    private final SportsRaceResultService raceService;
    private final com.manacommunity.api.sports.service.SportsFeedService feedService;
    private final com.manacommunity.api.user.service.LoggedInUserService loggedInUserService;

    @PostMapping("/result")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<SportsRaceResultResponse> recordResult(@Valid @RequestBody SportsRaceResultRequest request) {
        log.info("Recording race result matchId={}", request.matchId());
        SportsRaceResultResponse response = raceService.recordResult(request);
        if (feedService != null) {
            feedService.broadcastLiveFeedUpdate();
        }
        return ResponseEntity.ok(response);
    }

    /** Who can be given a time in this race. For scorers of the match's own community. */
    @GetMapping("/{matchId}/athletes")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<List<com.manacommunity.api.sports.dto.SportsRaceAthleteResponse>> getAthletes(
            @PathVariable Long matchId,
            @org.springframework.security.core.annotation.AuthenticationPrincipal
            com.manacommunity.api.user.security.UserPrincipal principal) {
        return ResponseEntity.ok(raceService.getAthletes(matchId, loggedInUserService.resolveContext(principal)));
    }

    @GetMapping("/{matchId}/results")
    public ResponseEntity<List<SportsRaceResultResponse>> getResults(@PathVariable Long matchId) {
        return ResponseEntity.ok(raceService.getResults(matchId));
    }

    @GetMapping("/{matchId}/heat/{heatNumber}")
    public ResponseEntity<List<SportsRaceResultResponse>> getHeatResults(
            @PathVariable Long matchId, @PathVariable Integer heatNumber) {
        return ResponseEntity.ok(raceService.getHeatResults(matchId, heatNumber));
    }

    @GetMapping("/player/{playerId}/history")
    public ResponseEntity<List<SportsRaceResultResponse>> getPlayerRaceHistory(@PathVariable Long playerId) {
        return ResponseEntity.ok(raceService.getPlayerRaceHistory(playerId));
    }

    @PostMapping("/{matchId}/recalculate-ranks")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<List<SportsRaceResultResponse>> recalculateRanks(@PathVariable Long matchId) {
        log.info("Recalculating race ranks matchId={}", matchId);
        raceService.updateRanks(matchId);
        return ResponseEntity.ok(raceService.getResults(matchId));
    }

    @PostMapping("/{matchId}/complete")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<Void> completeRace(@PathVariable Long matchId) {
        log.info("Completing race matchId={}", matchId);
        raceService.completeRace(matchId);
        if (feedService != null) {
            feedService.broadcastLiveFeedUpdate();
        }
        return ResponseEntity.ok().build();
    }
}
