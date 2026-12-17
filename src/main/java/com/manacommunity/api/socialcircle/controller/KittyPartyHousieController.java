package com.manacommunity.api.socialcircle.controller;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.module.ModuleRequired;
import com.manacommunity.api.socialcircle.dto.KittyPartyHousieDtos.*;
import com.manacommunity.api.socialcircle.dto.KittyPartyLeaderboardDtos.CircleLeaderboardResponse;
import com.manacommunity.api.socialcircle.service.KittyPartyHousieEngine;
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
@RequestMapping("/api/v1/kitty-games")
@RequiredArgsConstructor
public class KittyPartyHousieController {

    private final KittyPartyHousieEngine housieEngine;
    private final LoggedInUserService loggedInUserService;

    @PostMapping("/circles/{circleId}/rooms")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<GameRoomResponse> createRoom(
            @PathVariable Long circleId,
            @Valid @RequestBody CreateRoomRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        GameRoomResponse response = housieEngine.createRoom(circleId, user, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/circles/{circleId}/rooms")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<GameRoomResponse>> getCircleRooms(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(housieEngine.getCircleRooms(circleId, user));
    }

    @GetMapping("/rooms/{roomId}")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<GameRoomResponse> getRoomDetails(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(housieEngine.getRoomDetails(roomId, user));
    }

    @PostMapping("/rooms/{roomId}/join")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Object>> joinRoom(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        housieEngine.joinRoom(roomId, user);
        return ResponseEntity.ok(Map.of("success", true, "message", "Joined game room"));
    }

    @PostMapping("/rooms/join-by-code")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<GameRoomResponse> joinByCode(
            @Valid @RequestBody JoinByCodeRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        GameRoomResponse response = housieEngine.joinRoomByCode(user, request.getRoomCode());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/rooms/{roomId}/tickets")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<TicketResponse> generateTicket(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        TicketResponse ticket = housieEngine.generateTicketForPlayer(roomId, user);
        return ResponseEntity.status(HttpStatus.CREATED).body(ticket);
    }

    @GetMapping("/rooms/{roomId}/my-tickets")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<List<TicketResponse>> getMyTickets(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(housieEngine.getPlayerTickets(roomId, user.getId()));
    }

    @PostMapping("/rooms/{roomId}/start")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<Map<String, Object>> startGame(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        housieEngine.startGame(roomId, user);
        return ResponseEntity.ok(Map.of("success", true, "message", "Game started"));
    }

    @PostMapping("/rooms/{roomId}/call-number")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<CallNumberResponse> callNextNumber(
            @PathVariable Long roomId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(housieEngine.callNextNumber(roomId, user));
    }

    @PostMapping("/rooms/{roomId}/claim")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<WinnerClaimResponse> claimPrize(
            @PathVariable Long roomId,
            @Valid @RequestBody ClaimPrizeRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(housieEngine.claimPrize(roomId, user, request));
    }

    @GetMapping("/circles/{circleId}/leaderboard")
    @ModuleRequired(ModuleConstants.MODULE_SOCIAL_CIRCLES)
    public ResponseEntity<CircleLeaderboardResponse> getCircleLeaderboard(
            @PathVariable Long circleId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(housieEngine.getCircleLeaderboard(circleId, user));
    }
}
