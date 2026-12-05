package com.manacommunity.api.safety.controller;

import com.manacommunity.api.safety.dto.PatrolCheckpointResponse;
import com.manacommunity.api.safety.dto.PatrolLogResponse;
import com.manacommunity.api.safety.dto.PatrolScanRequest;
import com.manacommunity.api.safety.service.PatrolService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/guard/patrol", "/api/security/patrol"})
@RequiredArgsConstructor
public class GuardPatrolBridgeController {

    private final PatrolService patrolService;
    private final LoggedInUserService loggedInUserService;
    private final com.manacommunity.api.safety.rounds.PatrolRoundService patrolRounds;

    @GetMapping("/checkpoints")
    public ResponseEntity<List<PatrolCheckpointResponse>> getCheckpoints(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;
        if (communityId == null) return ResponseEntity.ok(List.of());
        return ResponseEntity.ok(patrolService.getCheckpoints(communityId));
    }

    @PostMapping("/scan")
    public ResponseEntity<PatrolLogResponse> scan(
            @Valid @RequestBody PatrolScanRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        var log = patrolService.scanCheckpoint(request, user);
        patrolRounds.recordScan(user, request.getCheckpointId());
        return ResponseEntity.status(HttpStatus.CREATED).body(log);
    }

    @GetMapping("/logs")
    public ResponseEntity<List<PatrolLogResponse>> logs(
            @RequestParam Long shiftId,
            @AuthenticationPrincipal UserPrincipal principal) {
        loggedInUserService.resolve(principal);
        return ResponseEntity.ok(patrolService.getPatrolLogs(shiftId));
    }

    @PostMapping("/session")
    public ResponseEntity<Map<String, Object>> startSession(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(patrolRounds.currentSession(loggedInUserService.resolve(principal)));
    }

    @GetMapping("/session")
    public ResponseEntity<Map<String, Object>> getCurrentSession(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(patrolRounds.currentSession(loggedInUserService.resolve(principal)));
    }
}
