package com.manacommunity.api.sports.controller;

import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.dto.SportsFanDtos.*;
import com.manacommunity.api.sports.service.SportsFanPicksService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.service.LoggedInUserService.ResolvedUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_SPORTS_MAIN;
import static com.manacommunity.api.constants.permissions.SportsPermissions.MANAGE_FAN_PICKS;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_FAN_PICKS;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MAIN;

@RestController
@RequestMapping("/api/sports/fan-picks")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class SportsFanPicksController {

    private final SportsFanPicksService fanPicksService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @PersistenceContext
    private EntityManager em;

    @GetMapping("/matches")
    public ResponseEntity<List<FanMatchCardResponse>> getMatches(
            @RequestParam(defaultValue = "ALL") String filter,
            @RequestParam(defaultValue = "CRICKET") String sport,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_FAN_PICKS, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            return ResponseEntity.ok(List.of());
        }
        return ResponseEntity.ok(fanPicksService.getMatchPicksFeed(ctx.communityId(), ctx.userId(), filter, sport));
    }

    @PostMapping
    public ResponseEntity<FanPickResponse> submitPick(
            @Valid @RequestBody FanPickRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_FAN_PICKS, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            throw new IllegalStateException("Community context required to submit a prediction");
        }
        return ResponseEntity.ok(fanPicksService.submitPick(ctx.userId(), ctx.communityId(), request));
    }

    @PutMapping("/{matchId}")
    public ResponseEntity<FanPickResponse> updatePick(
            @PathVariable Long matchId,
            @Valid @RequestBody FanPickRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_FAN_PICKS, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            throw new IllegalStateException("Community context required to update a prediction");
        }
        FanPickRequest normalized = new FanPickRequest(
                matchId,
                request.pickedSide(),
                request.powerPick(),
                request.playerPick(),
                request.scoreCall(),
                request.pollAnswer()
        );
        return ResponseEntity.ok(fanPicksService.submitPick(ctx.userId(), ctx.communityId(), normalized));
    }

    @GetMapping("/matches/{matchId}/my-pick")
    public ResponseEntity<FanPickResponse> getMyPickForMatch(
            @PathVariable Long matchId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_FAN_PICKS, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        FanPickResponse pick = fanPicksService.getMyPickForMatch(ctx.userId(), matchId);
        if (pick == null) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(pick);
    }

    @DeleteMapping("/{matchId}")
    public ResponseEntity<Void> withdrawPick(
            @PathVariable Long matchId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_FAN_PICKS, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        fanPicksService.withdrawPick(ctx.userId(), matchId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/leaderboard")
    @PreAuthorize("permitAll()")
    public ResponseEntity<List<FanLeaderboardEntryResponse>> getLeaderboard(
            @RequestParam(required = false) Long communityId,
            @AuthenticationPrincipal UserPrincipal principal) {
        ResolvedUser ctx = principal != null ? loggedInUserService.resolveContext(principal) : null;
        Long resolvedCommunityId = communityId != null ? communityId : (ctx != null ? ctx.communityId() : null);
        if (resolvedCommunityId == null) {
            return ResponseEntity.ok(List.of());
        }
        Long currentUserId = ctx != null ? ctx.userId() : null;
        return ResponseEntity.ok(fanPicksService.getLeaderboard(resolvedCommunityId, currentUserId));
    }

    @GetMapping("/me")
    public ResponseEntity<FanProfileResponse> getMyProfile(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_FAN_PICKS, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            return ResponseEntity.ok(new FanProfileResponse(
                    0, 0, 0, 0, 0, 0.0, 0, 0, 0, SportsFanPicksService.WEEKLY_POWER_PICK_LIMIT, 0,
                    List.of(), List.of()));
        }
        return ResponseEntity.ok(fanPicksService.getMyFanProfile(ctx.communityId(), ctx.userId()));
    }

    @PostMapping("/matches/{matchId}/resolve")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<Void> resolveMatch(
            @PathVariable Long matchId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, MANAGE_FAN_PICKS, CREATE_EDIT_SPORTS_MAIN);
        fanPicksService.resolvePicksForMatch(matchId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/matches/{matchId}/poll")
    @PreAuthorize("hasAnyRole('ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','SUPER_ADMIN')")
    public ResponseEntity<MatchPollResponse> upsertMatchPoll(
            @PathVariable Long matchId,
            @Valid @RequestBody MatchPollUpsertRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, MANAGE_FAN_PICKS, CREATE_EDIT_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            throw new IllegalStateException("Community context required to update a match poll");
        }
        return ResponseEntity.ok(fanPicksService.upsertMatchPoll(ctx.communityId(), matchId, ctx.userId(), request));
    }

    @PostMapping("/matches/{matchId}/poll/vote")
    public ResponseEntity<MatchPollResponse> voteMatchPoll(
            @PathVariable Long matchId,
            @Valid @RequestBody MatchPollVoteRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_FAN_PICKS, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            throw new IllegalStateException("Community context required to vote in a match poll");
        }
        return ResponseEntity.ok(fanPicksService.voteMatchPoll(ctx.communityId(), matchId, ctx.userId(), request.selectedOption()));
    }

    /**
     * Pure projection of submitted cricket scorecards (batting_entry + bowling_entry)
     * into a Squad Appearance Grid for a tournament config — no extra DB table required.
     */
    @GetMapping("/squad-appearances")
    public ResponseEntity<Map<String, Object>> getSquadAppearances(
            @RequestParam Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_FAN_PICKS, VIEW_SPORTS_MAIN);

        @SuppressWarnings("unchecked")
        List<Object[]> matchRows = em.createNativeQuery(
                "SELECT stm.id, stm.match_number, COALESCE(ta.team_name, stm.placeholder_team_a, 'Team A') AS team_a, " +
                "COALESCE(tb.team_name, stm.placeholder_team_b, 'Team B') AS team_b, stm.status, cs.mom_player_name " +
                "FROM sports_tournament_match stm " +
                "JOIN cricket_scorecard cs ON cs.match_id = stm.id " +
                "LEFT JOIN sports_tournament_team ta ON ta.id = stm.team_a_id " +
                "LEFT JOIN sports_tournament_team tb ON tb.id = stm.team_b_id " +
                "WHERE stm.config_id = :cfgId " +
                "ORDER BY stm.match_number ASC, stm.id ASC")
                .setParameter("cfgId", configId)
                .getResultList();

        List<Map<String, Object>> matches = new ArrayList<>();
        for (Object[] r : matchRows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("matchId", ((Number) r[0]).longValue());
            m.put("matchNumber", r[1] instanceof Number n ? n.intValue() : null);
            m.put("teamA", r[2] != null ? r[2].toString() : "Team A");
            m.put("teamB", r[3] != null ? r[3].toString() : "Team B");
            m.put("status", r[4] != null ? r[4].toString() : "COMPLETED");
            m.put("manOfMatch", r[5] != null ? r[5].toString() : null);
            matches.add(m);
        }

        @SuppressWarnings("unchecked")
        List<Object[]> batRows = em.createNativeQuery(
                "SELECT cs.match_id, be.player_name, COALESCE(be.batting_team_name, '') AS team_name, be.runs, be.balls " +
                "FROM batting_entry be " +
                "JOIN cricket_scorecard cs ON cs.id = be.scorecard_id " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " +
                "WHERE stm.config_id = :cfgId")
                .setParameter("cfgId", configId)
                .getResultList();

        @SuppressWarnings("unchecked")
        List<Object[]> bowlRows = em.createNativeQuery(
                "SELECT cs.match_id, bw.player_name, bw.wickets, bw.overs " +
                "FROM bowling_entry bw " +
                "JOIN cricket_scorecard cs ON cs.id = bw.scorecard_id " +
                "JOIN sports_tournament_match stm ON stm.id = cs.match_id " +
                "WHERE stm.config_id = :cfgId")
                .setParameter("cfgId", configId)
                .getResultList();

        Map<String, Map<String, Object>> playerMap = new LinkedHashMap<>();
        for (Object[] r : batRows) {
            Long matchId = ((Number) r[0]).longValue();
            String playerName = r[1] != null ? r[1].toString().trim() : "";
            if (playerName.isEmpty()) continue;
            String teamName = r[2] != null ? r[2].toString().trim() : "";
            String key = playerName.toLowerCase(Locale.ROOT);
            Map<String, Object> entry = playerMap.computeIfAbsent(key, k -> {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("playerName", playerName);
                p.put("teamName", teamName);
                p.put("appearances", new LinkedHashMap<Long, Map<String, Object>>());
                return p;
            });
            if (String.valueOf(entry.get("teamName")).isEmpty() && !teamName.isEmpty()) {
                entry.put("teamName", teamName);
            }
            @SuppressWarnings("unchecked")
            Map<Long, Map<String, Object>> app = (Map<Long, Map<String, Object>>) entry.get("appearances");
            Map<String, Object> cell = app.computeIfAbsent(matchId, k -> new LinkedHashMap<>());
            cell.put("played", true);
            cell.put("runs", r[3] instanceof Number n ? n.intValue() : 0);
            cell.put("balls", r[4] instanceof Number n ? n.intValue() : 0);
        }

        for (Object[] r : bowlRows) {
            Long matchId = ((Number) r[0]).longValue();
            String playerName = r[1] != null ? r[1].toString().trim() : "";
            if (playerName.isEmpty()) continue;
            String key = playerName.toLowerCase(Locale.ROOT);
            Map<String, Object> entry = playerMap.computeIfAbsent(key, k -> {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("playerName", playerName);
                p.put("teamName", "");
                p.put("appearances", new LinkedHashMap<Long, Map<String, Object>>());
                return p;
            });
            @SuppressWarnings("unchecked")
            Map<Long, Map<String, Object>> app = (Map<Long, Map<String, Object>>) entry.get("appearances");
            Map<String, Object> cell = app.computeIfAbsent(matchId, k -> new LinkedHashMap<>());
            cell.put("played", true);
            cell.put("wickets", r[2] instanceof Number n ? n.intValue() : 0);
            cell.put("overs", r[3] != null ? r[3].toString() : "0");
        }

        List<Map<String, Object>> players = new ArrayList<>();
        for (Map<String, Object> p : playerMap.values()) {
            @SuppressWarnings("unchecked")
            Map<Long, Map<String, Object>> app = (Map<Long, Map<String, Object>>) p.get("appearances");
            p.put("matchesPlayed", app.size());
            players.add(p);
        }
        players.sort((a, b) -> Integer.compare((Integer) b.get("matchesPlayed"), (Integer) a.get("matchesPlayed")));

        return ResponseEntity.ok(Map.of(
                "configId", configId,
                "matches", matches,
                "players", players
        ));
    }
}
