package com.manacommunity.api.sports.controller;
import com.manacommunity.api.sports.dto.SportsGenericMatchStateResponse;
import com.manacommunity.api.sports.dto.SportsGenericScoreRequest;
import com.manacommunity.api.sports.dto.SportsGenericScoreResponse;
import com.manacommunity.api.sports.dto.SportsPeriodScoreResponse;
import com.manacommunity.api.sports.dto.SportsPlayerMatchStatsResponse;
import com.manacommunity.api.sports.dto.SportsScoringConfigRequest;
import com.manacommunity.api.sports.dto.SportsScoringConfigResponse;


import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.scheduler.SportsGenericScoringService;
import jakarta.validation.Valid;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.Principal;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/tournament/match/generic")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class SportsGenericScoringController {

    private final SportsGenericScoringService scoringService;
    private final LoggedInUserService loggedInUserService;
    private final ObjectMapper objectMapper;
    private final com.manacommunity.platform.websocket.SportsMatchRedisPublisher redisPublisher;
    private final com.manacommunity.api.sports.service.SportsLiveScoreCacheService liveScoreCacheService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsFeedService feedService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsDashboardCacheService dashboardCacheService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsAnalyticsCacheService analyticsCacheService;

    @PostMapping("/score")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<SportsGenericScoreResponse> recordEvent(
            @Valid @RequestBody SportsGenericScoreRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        log.info("Recording generic score event matchId={}", request.matchId());
        AppUser user = loggedInUserService.resolve(principal);
        SportsGenericScoreResponse response = scoringService.recordEvent(request, user.getId());
        broadcastState(request.matchId());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{matchId}/undo")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<SportsGenericScoreResponse> undoLastEvent(
            @PathVariable Long matchId,
            @RequestParam(required = false) Long expectedVersion,
            @RequestParam(required = false) Long fencingToken,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        log.info("Undoing last generic score event matchId={} userId={}", matchId, userId);
        SportsGenericScoreResponse response = scoringService.undoLastEvent(matchId, userId, expectedVersion, fencingToken);
        broadcastState(matchId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{matchId}/state")
    public ResponseEntity<SportsGenericMatchStateResponse> getMatchState(@PathVariable Long matchId) {
        return ResponseEntity.ok(liveScoreCacheService.getGenericLiveSnapshot(matchId, () -> scoringService.getMatchState(matchId)));
    }

    @PostMapping("/{matchId}/period/{periodNumber}/complete")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<Void> completePeriod(
            @PathVariable Long matchId,
            @PathVariable Integer periodNumber,
            @RequestParam(required = false) Long expectedVersion,
            @RequestParam(required = false) Long fencingToken,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        log.info("Completing period matchId={} periodNumber={} userId={}", matchId, periodNumber, userId);
        scoringService.completePeriod(matchId, periodNumber, userId, expectedVersion, fencingToken);
        broadcastState(matchId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{matchId}/reopen")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<SportsGenericMatchStateResponse> reopenMatch(
            @PathVariable Long matchId,
            @RequestParam(required = false) Long expectedVersion,
            @RequestParam(required = false) Long fencingToken,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        log.info("Reopening generic match matchId={} userId={}", matchId, userId);
        SportsGenericMatchStateResponse response = scoringService.reopenMatch(
                matchId, userId, expectedVersion, fencingToken);
        broadcastAndRefreshFeeds(matchId);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{matchId}/period/{periodNumber}/score")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<SportsPeriodScoreResponse> recordPeriodResult(
            @PathVariable Long matchId,
            @PathVariable Integer periodNumber,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        log.info("Recording period score matchId={} periodNumber={} userId={}", matchId, periodNumber, userId);
        Integer scoreA = toInteger(body.get("scoreA"));
        Integer scoreB = toInteger(body.get("scoreB"));
        Long expectedVersion = toLong(body.get("expectedVersion"));
        Long fencingToken = toLong(body.get("fencingToken"));
        SportsPeriodScoreResponse response = scoringService.recordPeriodResult(
                matchId, periodNumber, scoreA, scoreB, userId, expectedVersion, fencingToken);
        broadcastAndRefreshFeeds(matchId);
        return ResponseEntity.ok(response);
    }

    @PutMapping("/{matchId}/periods")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<List<SportsPeriodScoreResponse>> replacePeriodScores(
            @PathVariable Long matchId,
            @RequestBody List<Map<String, Integer>> periods,
            @RequestParam(required = false) Long expectedVersion,
            @RequestParam(required = false) Long fencingToken,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = loggedInUserService.resolve(principal).getId();
        log.info("Replacing period scores matchId={} count={} userId={}",
                matchId, periods != null ? periods.size() : 0, userId);
        List<SportsPeriodScoreResponse> response = scoringService.replacePeriodScores(
                matchId, periods, userId, expectedVersion, fencingToken);
        broadcastAndRefreshFeeds(matchId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{matchId}/player-stats")
    public ResponseEntity<List<SportsPlayerMatchStatsResponse>> getPlayerMatchStats(@PathVariable Long matchId) {
        return ResponseEntity.ok(scoringService.getPlayerMatchStats(matchId));
    }

    @PostMapping("/scoring-config")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<SportsScoringConfigResponse> saveScoringConfig(
            @Valid @RequestBody SportsScoringConfigRequest request,
            @RequestParam(defaultValue = "false") boolean clearMatchOverrides) {
        log.info("Saving scoring config configId={} clearMatchOverrides={}", request.configId(), clearMatchOverrides);
        SportsScoringConfigResponse saved = scoringService.saveScoringConfig(request, clearMatchOverrides);
        if (request.configId() != null) {
            for (Long mid : scoringService.getMatchIdsByConfigId(request.configId())) {
                liveScoreCacheService.invalidateGeneric(mid);
            }
        }
        return ResponseEntity.ok(saved);
    }

    @GetMapping("/scoring-config/{configId}")
    public ResponseEntity<SportsScoringConfigResponse> getScoringConfig(@PathVariable Long configId) {
        SportsScoringConfigResponse response = scoringService.getScoringConfig(configId);
        if (response == null) {
            throw new ResourceNotFoundException("ScoringConfig", configId);
        }
        return ResponseEntity.ok(response);
    }

    @GetMapping("/scoring-config/defaults/{sportType}")
    public ResponseEntity<SportsScoringConfigResponse> getDefaultScoringConfig(@PathVariable String sportType) {
        return ResponseEntity.ok(scoringService.getDefaultScoringConfig(sportType));
    }

    @GetMapping("/match/{matchId}/config")
    public ResponseEntity<SportsScoringConfigResponse> getMatchConfig(@PathVariable Long matchId) {
        return ResponseEntity.ok(scoringService.getEffectiveMatchConfig(matchId));
    }

    @PutMapping("/match/{matchId}/config-override")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<SportsScoringConfigResponse> updateMatchConfigOverride(
            @PathVariable Long matchId,
            @RequestBody Map<String, Object> body) {
        String overrideJson;
        if (body.containsKey("overrideJson") && body.get("overrideJson") instanceof String s) {
            overrideJson = s;
        } else {
            try {
                overrideJson = objectMapper.writeValueAsString(body);
            } catch (Exception e) {
                overrideJson = "{}";
            }
        }
        log.info("Updating config override for matchId={}: {}", matchId, overrideJson);
        scoringService.updateMatchConfigOverride(matchId, overrideJson);
        liveScoreCacheService.invalidate(matchId);
        SportsScoringConfigResponse effective = scoringService.getEffectiveMatchConfig(matchId);
        boolean isCricket = effective != null && effective.sportType() != null
                && effective.sportType().toUpperCase(java.util.Locale.ROOT).contains("CRICKET");
        if (!isCricket) {
            broadcastState(matchId);
        }
        return ResponseEntity.ok(effective);
    }

    @MessageMapping("/generic-match/{matchId}/score")
    public void handleScore(@DestinationVariable Long matchId, SportsGenericScoreRequest request, Principal principal) {
        if (principal == null) throw new org.springframework.security.access.AccessDeniedException("Authentication required");
        Long userId = Long.parseLong(principal.getName());
        scoringService.recordEvent(request, userId);
        broadcastState(matchId);
    }

    @MessageMapping("/generic-match/{matchId}/undo")
    public void handleUndo(
            @DestinationVariable Long matchId,
            @Payload(required = false) Map<String, Object> payload,
            Principal principal) {
        if (principal == null) throw new org.springframework.security.access.AccessDeniedException("Authentication required");
        Long userId = Long.parseLong(principal.getName());
        Long expectedVersion = payload != null ? toLong(payload.get("expectedVersion")) : null;
        Long fencingToken = payload != null ? toLong(payload.get("fencingToken")) : null;
        scoringService.undoLastEvent(matchId, userId, expectedVersion, fencingToken);
        broadcastState(matchId);
    }

    @MessageExceptionHandler(Exception.class)
    @SendToUser("/queue/errors")
    public Map<String, String> handleScoringError(Exception ex) {
        log.warn("Generic scoring WebSocket command rejected: {}", ex.getMessage());
        return Map.of("error", ex.getMessage() != null ? ex.getMessage() : "Score update rejected");
    }

    private Integer toInteger(Object value) {
        if (value instanceof Number n) return n.intValue();
        if (value instanceof String s && !s.isBlank()) {
            try { return Integer.parseInt(s); } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private Long toLong(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value instanceof String s && !s.isBlank()) {
            try { return Long.parseLong(s); } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private void broadcastState(Long matchId) {
        SportsGenericMatchStateResponse state = scoringService.getMatchState(matchId);
        liveScoreCacheService.setGenericLiveSnapshot(matchId, state);
        redisPublisher.publishEvent(state, matchId);
    }

    private void broadcastAndRefreshFeeds(Long matchId) {
        broadcastState(matchId);
        if (dashboardCacheService != null) {
            dashboardCacheService.invalidateAll();
        }
        if (analyticsCacheService != null) {
            analyticsCacheService.invalidateAll();
        }
        if (feedService != null) {
            feedService.broadcastLiveFeedUpdate();
        }
    }
}
