package com.manacommunity.api.sports.controller;

import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.dto.LiveStreamSummary;
import com.manacommunity.api.sports.dto.SportsStreamCameraRequest;
import com.manacommunity.api.sports.dto.SportsStreamChatRequest;
import com.manacommunity.api.sports.dto.SportsStreamResponse;
import com.manacommunity.api.sports.dto.SportsStreamStartRequest;
import com.manacommunity.api.sports.dto.StreamTarget;
import com.manacommunity.api.sports.service.SportsStreamService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_SPORTS_MAIN;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MAIN;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MENU;

@RestController
@RequiredArgsConstructor
public class SportsStreamController {

    private static final String STREAM = "/api/sports/matches/{matchId}/stream";

    private final SportsStreamService streamService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @GetMapping("/api/sports/streams/live")
    public ResponseEntity<List<LiveStreamSummary>> liveStreams(@AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MENU, VIEW_SPORTS_MAIN);
        return ResponseEntity.ok(streamService.liveStreams(StreamTarget.Kind.MATCH, loggedInUserService.resolve(principal)));
    }

    @GetMapping(STREAM)
    public ResponseEntity<SportsStreamResponse> getStream(
            @PathVariable Long matchId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MENU, VIEW_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(streamService.getStream(StreamTarget.match(matchId), user));
    }

    @PostMapping(STREAM + "/start")
    public ResponseEntity<SportsStreamResponse> startStream(
            @PathVariable Long matchId,
            @Valid @RequestBody(required = false) SportsStreamStartRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(streamService.startStream(StreamTarget.match(matchId), request != null ? request.getTitle() : null, user));
    }

    @PutMapping(STREAM + "/end")
    public ResponseEntity<SportsStreamResponse> endStream(
            @PathVariable Long matchId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(streamService.endStream(StreamTarget.match(matchId), user));
    }

    @PostMapping(STREAM + "/cameras")
    public ResponseEntity<SportsStreamResponse> addCamera(
            @PathVariable Long matchId,
            @Valid @RequestBody SportsStreamCameraRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(streamService.addCamera(StreamTarget.match(matchId), request, user));
    }

    @DeleteMapping(STREAM + "/cameras/{cameraId}")
    public ResponseEntity<SportsStreamResponse> removeCamera(
            @PathVariable Long matchId,
            @PathVariable Long cameraId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(streamService.removeCamera(StreamTarget.match(matchId), cameraId, user));
    }

    @PutMapping(STREAM + "/cameras/{cameraId}/active")
    public ResponseEntity<SportsStreamResponse> switchCamera(
            @PathVariable Long matchId,
            @PathVariable Long cameraId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(streamService.switchActiveCamera(StreamTarget.match(matchId), cameraId, user));
    }

    @PostMapping(STREAM + "/chat")
    public ResponseEntity<SportsStreamResponse> postMessage(
            @PathVariable Long matchId,
            @Valid @RequestBody SportsStreamChatRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (request.isCommentary()) {
            permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(streamService.postCommentary(StreamTarget.match(matchId), request.getText(), user));
        }
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MENU, VIEW_SPORTS_MAIN);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(streamService.postMessage(StreamTarget.match(matchId), request.getText(), user));
    }
}
