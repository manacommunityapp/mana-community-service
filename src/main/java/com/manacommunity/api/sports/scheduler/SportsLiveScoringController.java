package com.manacommunity.api.sports.scheduler;

import com.manacommunity.api.sports.dto.BallEventRequest;
import com.manacommunity.api.sports.dto.BallEventResponse;
import com.manacommunity.api.sports.dto.SportsLiveMatchStateResponse;
import com.manacommunity.api.sports.dto.SportsMatchDeltaEvent;
import com.manacommunity.api.sports.repository.SportsMatchEventOutboxRepository;
import com.manacommunity.api.sports.service.SportsFeedCacheService;
import com.manacommunity.api.sports.service.SportsLiveScoreCacheService;
import com.manacommunity.api.sports.service.SportsMatchScorecardExportService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.platform.websocket.SportsMatchRedisPublisher;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Slf4j
@RestController
@RequiredArgsConstructor
public class SportsLiveScoringController {

    private final SportsLiveScoringService liveScoringService;
    private final SportsLiveScoreCacheService liveScoreCacheService;
    private final SportsMatchRedisPublisher redisPublisher;
    private final SportsMatchEventOutboxRepository outboxRepository;
    private final SportsScorerConcurrencySupport concurrencySupport;
    private final SportsMatchScorecardExportService scorecardExportService;
    private final SportsFeedCacheService feedCacheService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsDashboardCacheService dashboardCacheService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.sports.service.SportsAnalyticsCacheService analyticsCacheService;

    @MessageMapping("/match/{matchId}/ball")
    public void handleBallEvent(@DestinationVariable Long matchId, BallEventRequest req, Principal principal) {
        if (principal == null) throw new org.springframework.security.access.AccessDeniedException("Authentication required");
        Long userId = Long.parseLong(principal.getName());
        requireSameMatch(matchId, req);
        BallEventResponse response = liveScoringService.recordBall(req, userId);
        SportsLiveMatchStateResponse state = publishState(matchId, "BALL_SCORED", response);
    }

    @MessageMapping("/match/{matchId}/undo")
    public void handleUndo(@DestinationVariable Long matchId, Map<String, Object> payload, Principal principal) {
        if (principal == null) throw new org.springframework.security.access.AccessDeniedException("Authentication required");
        Long userId = Long.parseLong(principal.getName());
        Integer inningsNumber = extractInt(payload, "inningsNumber", 1);
        Long expectedVersion = extractLong(payload, "expectedVersion");
        Long fencingToken = extractLong(payload, "fencingToken");
        BallEventResponse response = liveScoringService.undoLastBall(
                matchId, inningsNumber, userId, expectedVersion, fencingToken);
        SportsLiveMatchStateResponse state = publishState(matchId, "UNDO_BALL", response);
    }

    @MessageMapping("/match/{matchId}/startInnings")
    public void handleStartInnings(@DestinationVariable Long matchId, Map<String, Object> payload, Principal principal) {
        if (principal == null) throw new org.springframework.security.access.AccessDeniedException("Authentication required");
        Long userId = Long.parseLong(principal.getName());
        Integer inningsNumber = extractInt(payload, "inningsNumber", 1);
        Long expectedVersion = extractLong(payload, "expectedVersion");
        Long fencingToken = extractLong(payload, "fencingToken");
        liveScoringService.startInnings(matchId, inningsNumber, userId, expectedVersion, fencingToken);
        publishState(matchId, "START_INNINGS", null);
    }

    @MessageExceptionHandler(Exception.class)
    @SendToUser("/queue/errors")
    public Map<String, String> handleScoringError(Exception ex) {
        log.warn("Cricket live scoring WebSocket command rejected: {}", ex.getMessage());
        return Map.of("error", ex.getMessage() != null ? ex.getMessage() : "Ball update rejected");
    }

    private Integer extractInt(Map<String, Object> payload, String key, int defaultValue) {
        if (payload == null) return defaultValue;
        Object raw = payload.get(key);
        if (raw instanceof Number n) return n.intValue();
        if (raw instanceof String s && !s.isBlank()) {
            try { return Integer.parseInt(s); } catch (NumberFormatException ignored) {}
        }
        return defaultValue;
    }

    private Long extractLong(Map<String, Object> payload, String key) {
        if (payload == null) return null;
        Object raw = payload.get(key);
        if (raw instanceof Number n) return n.longValue();
        if (raw instanceof String s && !s.isBlank()) {
            try { return Long.parseLong(s); } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    @GetMapping("/api/tournament/match/{matchId}/live")
    public SportsLiveMatchStateResponse getLiveState(@PathVariable Long matchId) {
        return liveScoreCacheService.getLiveSnapshot(matchId, () -> liveScoringService.getMatchState(matchId));
    }

    /**
     * GET /api/tournament/match/{matchId}/events?afterSequence=155
     * Returns missed live scoring events for client reconnect / gap recovery.
     */
    @GetMapping("/api/tournament/match/{matchId}/events")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<SportsMatchEventOutbox>> getMissedEvents(
            @PathVariable Long matchId,
            @RequestParam(defaultValue = "0") Long afterSequence) {
        log.info("Fetching missed scoring events for matchId={} afterSequence={}", matchId, afterSequence);
        List<SportsMatchEventOutbox> missed = outboxRepository
                .findByMatchIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(matchId, afterSequence);
        return ResponseEntity.ok(missed);
    }

    /**
     * GET /api/sports/matches/{matchId}/balls
     * Returns all non-undone ball events for a match, optionally filtered by innings.
     * Used by cricket analytics charts (Wagon Wheel, Manhattan, Worm, Pitch Map).
     */
    @GetMapping("/api/sports/matches/{matchId}/balls")
    @PreAuthorize("isAuthenticated()")
    public List<BallEventResponse> getBallEvents(
            @PathVariable Long matchId,
            @RequestParam(required = false) Integer innings) {
        log.info("GET ball events matchId={} innings={}", matchId, innings);
        return liveScoringService.getBallEvents(matchId, innings);
    }

    @PostMapping("/api/tournament/match/{matchId}/ball")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public BallEventResponse recordBallRest(@PathVariable Long matchId,
                                            @Valid @RequestBody BallEventRequest req,
                                            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        log.info("Recording ball event matchId={} userId={}", matchId, userId);
        requireSameMatch(matchId, req);
        BallEventResponse response = liveScoringService.recordBall(req, userId);
        SportsLiveMatchStateResponse state = publishState(matchId, "BALL_SCORED", response);
        return response.withConcurrency(state.matchVersion(), state.scorerFencingToken());
    }

    @PostMapping("/api/tournament/match/{matchId}/undo")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public BallEventResponse undoBallRest(@PathVariable Long matchId,
                                          @RequestParam(defaultValue = "1") Integer inningsNumber,
                                          @RequestParam(required = false) Long expectedVersion,
                                          @RequestParam(required = false) Long fencingToken,
                                          @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        log.info("Undoing last ball matchId={} inningsNumber={} userId={}", matchId, inningsNumber, userId);
        BallEventResponse response = liveScoringService.undoLastBall(
                matchId, inningsNumber, userId, expectedVersion, fencingToken);
        SportsLiveMatchStateResponse state = publishState(matchId, "UNDO_BALL", response);
        return response.withConcurrency(state.matchVersion(), state.scorerFencingToken());
    }

    /** Replaces the last ball of an innings in one step. */
    @PostMapping("/api/tournament/match/{matchId}/correct-last-ball")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public BallEventResponse correctLastBall(@PathVariable Long matchId,
                                             @Valid @RequestBody BallEventRequest req,
                                             @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        requireSameMatch(matchId, req);
        BallEventResponse response = liveScoringService.correctLastBall(req, userId);
        SportsLiveMatchStateResponse state = publishState(matchId, "BALL_SCORED", response);
        return response.withConcurrency(state.matchVersion(), state.scorerFencingToken());
    }

    /** Edits any active ball in an innings (runs, extras, players, wicket) and recalculates running totals. */
    @PostMapping("/api/tournament/match/{matchId}/balls/{ballId}/edit")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public BallEventResponse editBall(@PathVariable Long matchId,
                                      @PathVariable Long ballId,
                                      @Valid @RequestBody com.manacommunity.api.sports.dto.EditBallRequest req,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        BallEventResponse response = liveScoringService.editBall(matchId, ballId, req, userId);
        SportsLiveMatchStateResponse state = publishState(matchId, "BALL_EDITED", response);
        if (dashboardCacheService != null) {
            dashboardCacheService.invalidateAll();
        }
        if (analyticsCacheService != null) {
            analyticsCacheService.invalidateAll();
        }
        return response.withConcurrency(state.matchVersion(), state.scorerFencingToken());
    }

    @PostMapping("/api/tournament/match/{matchId}/start-innings")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public SportsLiveMatchStateResponse startInnings(@PathVariable Long matchId,
                                                     @RequestParam(defaultValue = "2") Integer inningsNumber,
                                                     @RequestParam(required = false) Long expectedVersion,
                                                     @RequestParam(required = false) Long fencingToken,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        liveScoringService.startInnings(matchId, inningsNumber, userId, expectedVersion, fencingToken);
        return publishState(matchId, "START_INNINGS", null);
    }

    /** Reopens a completed cricket match back to LIVE without undoing deliveries so scoring can continue or be edited. */
    @PostMapping("/api/tournament/match/{matchId}/reopen")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public SportsLiveMatchStateResponse reopenMatch(@PathVariable Long matchId,
                                                    @RequestParam(required = false) Long expectedVersion,
                                                    @RequestParam(required = false) Long fencingToken,
                                                    @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        liveScoringService.reopenMatch(matchId, userId, expectedVersion, fencingToken);
        SportsLiveMatchStateResponse state = publishState(matchId, "MATCH_REOPENED", null);
        if (dashboardCacheService != null) {
            dashboardCacheService.invalidateAll();
        }
        if (analyticsCacheService != null) {
            analyticsCacheService.invalidateAll();
        }
        return state;
    }

    @PostMapping("/api/tournament/match/{matchId}/pause")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public SportsLiveMatchStateResponse pause(@PathVariable Long matchId,
                                              @RequestParam(defaultValue = "true") boolean paused,
                                              @RequestParam(required = false) Long fencingToken,
                                              @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        liveScoringService.setPaused(matchId, paused, userId, fencingToken);
        return publishState(matchId, paused ? "MATCH_PAUSED" : "MATCH_RESUMED", null);
    }

    private SportsLiveMatchStateResponse publishState(Long matchId, String eventType, BallEventResponse ball) {
        SportsLiveMatchStateResponse state = liveScoringService.getMatchState(matchId);
        liveScoreCacheService.setLiveSnapshot(matchId, state);
        // Without this the feed's live strip serves the previous score until the cache expires.
        feedCacheService.invalidateLiveFeed();
        redisPublisher.publishEvent(buildDeltaEvent(matchId, eventType, ball, state), matchId);
        return state;
    }

    /** The match is authorised and published by the path, so the body must not name another. */
    private static void requireSameMatch(Long matchId, BallEventRequest req) {
        if (!Objects.equals(matchId, req.matchId())) {
            throw new com.manacommunity.api.exception.InvalidInputException(
                    "The ball's matchId does not match the match being scored.");
        }
    }

    /** Null when neither innings names the team, so clients keep the score they already have. */
    private static String teamScore(SportsLiveMatchStateResponse state, Long teamId) {
        if (teamId == null) return null;
        int current = state.currentInnings() != null ? state.currentInnings() : 1;
        var first = state.innings1();
        var second = state.innings2();
        if (first != null && teamId.equals(first.battingTeamId())) return inningsScore(first);
        if (second != null && teamId.equals(second.battingTeamId())) {
            return current >= 2 ? inningsScore(second) : "";
        }
        return null;
    }

    private static String inningsScore(SportsLiveMatchStateResponse.InningsState innings) {
        return innings.totalRuns() + "/" + innings.totalWickets() + " (" + innings.totalOvers() + " ov)";
    }

    private SportsMatchDeltaEvent buildDeltaEvent(Long matchId, String eventType, BallEventResponse ball, SportsLiveMatchStateResponse state) {
        long seq = liveScoreCacheService.getLatestSequence(matchId);
        if (seq <= 0L) {
            seq = liveScoreCacheService.getNextSequence(matchId);
        }

        SportsMatchDeltaEvent.ScoreSummary scoreSummary = null;
        SportsMatchDeltaEvent.LastBallSummary lastBallSummary = null;
        SportsMatchDeltaEvent.StrikerSummary strikerSummary = null;
        SportsMatchDeltaEvent.NonStrikerSummary nonStrikerSummary = null;
        SportsMatchDeltaEvent.BowlerSummary bowlerSummary = null;

        if (ball != null) {
            lastBallSummary = new SportsMatchDeltaEvent.LastBallSummary(
                    ball.ballNumber(),
                    ball.overNumber(),
                    ball.deliveryNumber(),
                    ball.runsScored(),
                    ball.extrasRuns(),
                    ball.extrasType(),
                    ball.isBoundary(),
                    ball.isSix(),
                    ball.isWicket(),
                    ball.dismissalType(),
                    ball.commentary()
            );
        }

        if (state != null) {
            var activeInnings = state.currentInnings() != null && state.currentInnings() == 2 && state.innings2() != null
                    ? state.innings2() : state.innings1();
            if (activeInnings != null) {
                scoreSummary = new SportsMatchDeltaEvent.ScoreSummary(
                        state.teamAName(),
                        state.teamBName(),
                        state.innings1() != null ? state.innings1().totalRuns() + "/" + state.innings1().totalWickets() + " (" + state.innings1().totalOvers() + " ov)" : "0/0",
                        state.innings2() != null ? state.innings2().totalRuns() + "/" + state.innings2().totalWickets() + " (" + state.innings2().totalOvers() + " ov)" : null,
                        activeInnings.totalRuns(),
                        activeInnings.totalWickets(),
                        activeInnings.totalOvers(),
                        activeInnings.runRate(),
                        state.target(),
                        null,
                        teamScore(state, state.teamAId()),
                        teamScore(state, state.teamBId())
                );

                if (activeInnings.batters() != null) {
                    for (var b : activeInnings.batters()) {
                        if (Objects.equals(b.playerId(), state.batsmanOnStrikeId())) {
                            strikerSummary = new SportsMatchDeltaEvent.StrikerSummary(
                                    b.playerId(), b.playerName(), b.runs(), b.balls(), b.fours(), b.sixes(), b.strikeRate()
                            );
                        } else if (Objects.equals(b.playerId(), state.batsmanNonStrikeId())) {
                            nonStrikerSummary = new SportsMatchDeltaEvent.NonStrikerSummary(
                                    b.playerId(), b.playerName(), b.runs(), b.balls()
                            );
                        }
                    }
                }

                if (activeInnings.bowlers() != null) {
                    for (var bw : activeInnings.bowlers()) {
                        if (Objects.equals(bw.playerId(), state.currentBowlerId())) {
                            bowlerSummary = new SportsMatchDeltaEvent.BowlerSummary(
                                    bw.playerId(), bw.playerName(), bw.overs(), bw.maidens(), bw.runs(), bw.wickets(), bw.economy()
                            );
                            break;
                        }
                    }
                }
            }
        }

        SportsMatchDeltaEvent delta = new SportsMatchDeltaEvent(
                matchId,
                seq,
                eventType,
                "CRICKET",
                state != null ? state.status() : "LIVE",
                state != null ? state.currentInnings() : 1,
                scoreSummary,
                lastBallSummary,
                strikerSummary,
                nonStrikerSummary,
                bowlerSummary,
                ball != null ? ball.commentary() : eventType,
                Instant.now()
        );
        // Outbox durability is handled inside SportsLiveScoringService.@Transactional via SportsMatchEventOutboxRelay
        return delta;
    }

    @PostMapping("/api/tournament/match/{matchId}/scorer-lease/claim")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public SportsScorerConcurrencySupport.ScorerLeaseResponse claimScorerLease(
            @PathVariable Long matchId,
            @RequestParam(defaultValue = "false") boolean takeover,
            @RequestParam(required = false) Integer ttlMinutes,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        SportsScorerConcurrencySupport.ScorerLeaseResponse response =
                concurrencySupport.claimLease(matchId, userId, takeover, ttlMinutes);
        liveScoreCacheService.invalidate(matchId);
        return response;
    }

    @PostMapping("/api/tournament/match/{matchId}/scorer-lease/heartbeat")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public SportsScorerConcurrencySupport.ScorerLeaseResponse heartbeatScorerLease(
            @PathVariable Long matchId,
            @RequestParam(required = false) Long fencingToken,
            @RequestParam(required = false) Integer ttlMinutes,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        SportsScorerConcurrencySupport.ScorerLeaseResponse response =
                concurrencySupport.heartbeatLease(matchId, userId, fencingToken, ttlMinutes);
        liveScoreCacheService.invalidate(matchId);
        return response;
    }

    @PostMapping("/api/tournament/match/{matchId}/scorer-lease/release")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<Void> releaseScorerLease(
            @PathVariable Long matchId,
            @RequestParam(required = false) Long fencingToken,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal != null ? principal.getId() : null;
        concurrencySupport.releaseLease(matchId, userId, fencingToken);
        liveScoreCacheService.invalidate(matchId);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/api/tournament/match/{matchId}/scorecard/export")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<byte[]> exportScorecardCsv(@PathVariable Long matchId) {
        String csv = scorecardExportService.exportMatchScorecardCsv(matchId);
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"match-" + matchId + "-scorecard.csv\"")
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
