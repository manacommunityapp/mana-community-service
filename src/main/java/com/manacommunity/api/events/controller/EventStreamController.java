package com.manacommunity.api.events.controller;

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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class EventStreamController {

    private static final String STREAM = "/api/events/{eventId}/stream";

    /** The same people who may open or edit the event itself; see EventController. */
    private static final String VIEW = "hasAnyRole('USER','RESIDENT','OWNER','TENANT','MEMBER','ADMIN','COMMUNITY_ADMIN',"
            + "'EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') or hasAnyAuthority('View Events', 'View Event Dashboard')";
    private static final String MANAGE = "hasAnyRole('ADMIN','COMMUNITY_ADMIN','EVENT_ADMIN','EVENTS_ADMIN','SUPER_ADMIN') "
            + "or hasAnyAuthority('Create Event', 'Create/Edit Event Schedule', 'Manage Event Dashboard')";

    private final SportsStreamService streamService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/api/events/streams/live")
    @PreAuthorize(VIEW)
    public ResponseEntity<List<LiveStreamSummary>> liveStreams(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(streamService.liveStreams(StreamTarget.Kind.EVENT, loggedInUserService.resolve(principal)));
    }

    @GetMapping(STREAM)
    @PreAuthorize(VIEW)
    public ResponseEntity<SportsStreamResponse> getStream(
            @PathVariable Long eventId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(streamService.getStream(StreamTarget.event(eventId), user));
    }

    @PostMapping(STREAM + "/start")
    @PreAuthorize(MANAGE)
    public ResponseEntity<SportsStreamResponse> startStream(
            @PathVariable Long eventId,
            @Valid @RequestBody(required = false) SportsStreamStartRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(streamService.startStream(StreamTarget.event(eventId), request != null ? request.getTitle() : null, user));
    }

    @PutMapping(STREAM + "/end")
    @PreAuthorize(MANAGE)
    public ResponseEntity<SportsStreamResponse> endStream(
            @PathVariable Long eventId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(streamService.endStream(StreamTarget.event(eventId), user));
    }

    @PostMapping(STREAM + "/cameras")
    @PreAuthorize(MANAGE)
    public ResponseEntity<SportsStreamResponse> addCamera(
            @PathVariable Long eventId,
            @Valid @RequestBody SportsStreamCameraRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(streamService.addCamera(StreamTarget.event(eventId), request, user));
    }

    @DeleteMapping(STREAM + "/cameras/{cameraId}")
    @PreAuthorize(MANAGE)
    public ResponseEntity<SportsStreamResponse> removeCamera(
            @PathVariable Long eventId,
            @PathVariable Long cameraId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(streamService.removeCamera(StreamTarget.event(eventId), cameraId, user));
    }

    @PutMapping(STREAM + "/cameras/{cameraId}/active")
    @PreAuthorize(MANAGE)
    public ResponseEntity<SportsStreamResponse> switchCamera(
            @PathVariable Long eventId,
            @PathVariable Long cameraId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(streamService.switchActiveCamera(StreamTarget.event(eventId), cameraId, user));
    }

    @PostMapping(STREAM + "/chat")
    @PreAuthorize(VIEW)
    public ResponseEntity<SportsStreamResponse> postMessage(
            @PathVariable Long eventId,
            @Valid @RequestBody SportsStreamChatRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(streamService.postMessage(StreamTarget.event(eventId), request.getText(), loggedInUserService.resolve(principal)));
    }

    @PostMapping(STREAM + "/commentary")
    @PreAuthorize(MANAGE)
    public ResponseEntity<SportsStreamResponse> postCommentary(
            @PathVariable Long eventId,
            @Valid @RequestBody SportsStreamChatRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(streamService.postCommentary(StreamTarget.event(eventId), request.getText(), loggedInUserService.resolve(principal)));
    }
}
