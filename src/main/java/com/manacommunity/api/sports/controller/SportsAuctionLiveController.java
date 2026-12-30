package com.manacommunity.api.sports.controller;
import com.manacommunity.api.sports.dto.PlayerWithBidResponse;
import com.manacommunity.api.sports.dto.AssignPlayerRequest;
import com.manacommunity.api.sports.dto.EditLastBidRequest;
import com.manacommunity.api.sports.dto.SoldPlayerRequest;
import com.manacommunity.api.sports.dto.UpdateSoldPlayerRequest;
import com.manacommunity.api.sports.dto.SportsAuctionBidResponse;
import com.manacommunity.api.sports.dto.SportsAuctionPlayerResponse;
import com.manacommunity.api.sports.dto.SportsAuctionTeamResponse;
import com.manacommunity.api.sports.dto.SportsAuctionUndoResponse;


import com.manacommunity.api.dto.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.sports.model.SportsAuctionBid;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.sports.service.SportsAuctionService;
import com.manacommunity.api.sports.service.SportsAuctionTeamService;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.service.PermissionCheckService;
import static com.manacommunity.api.constants.PermissionConstants.*;
import static com.manacommunity.api.constants.permissions.SportsPermissions.*;
import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_LIVE_AUCTION;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_LIVE_AUCTION;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/auction/live")
@RequiredArgsConstructor
public class SportsAuctionLiveController {

    private final SportsAuctionService auctionService;
    private final SportsAuctionTeamService auctionTeamService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @GetMapping("/{configId}/current-player")
    public ResponseEntity<PlayerWithBidResponse> getCurrentPlayer(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        return ResponseEntity.ok(auctionService.getCurrentPlayer(configId));
    }

    @GetMapping("/{configId}/random-player")
    public ResponseEntity<PlayerWithBidResponse> pickRandomPlayer(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        return ResponseEntity.ok(auctionService.pickRandomPlayer(configId));
    }

    @PostMapping("/bid")
    public ResponseEntity<SportsAuctionBidResponse> placeBid(
            @Valid @RequestBody BidRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        log.info("Placing bid playerId={} teamId={}", req.playerId(), req.teamId());
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(req.configId(), loggedInUser);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(toBidResponse(auctionService.placeBid(req, loggedInUser.getId())));
    }

    @PutMapping("/bid/last")
    public ResponseEntity<SportsAuctionBidResponse> editLastBid(
            @Valid @RequestBody EditLastBidRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        log.info("Editing last bid playerId={} teamId={} amount={}", req.playerId(), req.teamId(), req.bidAmount());
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(req.playerId(), loggedInUser);
        return ResponseEntity.ok(toBidResponse(auctionService.editLastBid(req, loggedInUser.getId())));
    }

    @DeleteMapping("/{playerId}/last-bid")
    public ResponseEntity<PlayerWithBidResponse> deleteLastBid(
            @PathVariable Long playerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        log.info("Deleting last bid playerId={}", playerId);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(playerId, loggedInUser);
        return ResponseEntity.ok(auctionService.deleteLastBid(playerId, loggedInUser.getId()));
    }

    @PostMapping("/sold")
    public ResponseEntity<SportsAuctionPlayerResponse> soldPlayer(
            @Valid @RequestBody SoldPlayerRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        log.info("Marking player as sold playerId={} rtmUsed={}", req.playerId(), req.rtmUsed());
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(req.playerId(), loggedInUser);
        SportsAuctionPlayer player = auctionService.soldPlayer(req, loggedInUser.getId());
        return ResponseEntity.ok(auctionService.toPlayerResponse(player));
    }

    @PutMapping("/sold")
    public ResponseEntity<SportsAuctionPlayerResponse> updateSoldPlayer(
            @Valid @RequestBody UpdateSoldPlayerRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        log.info("Updating sold player playerId={} teamId={} soldPrice={}", req.playerId(), req.teamId(), req.soldPrice());
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(req.playerId(), loggedInUser);
        SportsAuctionPlayer player = auctionService.updateSoldPlayer(req, loggedInUser.getId());
        return ResponseEntity.ok(auctionService.toPlayerResponse(player));
    }

    @PostMapping("/sold/{playerId}/requeue")
    public ResponseEntity<SportsAuctionPlayerResponse> requeueSoldPlayer(
            @PathVariable Long playerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        log.info("Requeueing sold player playerId={}", playerId);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(playerId, loggedInUser);
        SportsAuctionPlayer player = auctionService.requeueSoldPlayer(playerId, loggedInUser.getId());
        return ResponseEntity.ok(auctionService.toPlayerResponse(player));
    }

    @PostMapping("/assign")
    public ResponseEntity<SportsAuctionPlayerResponse> assignPlayer(
            @Valid @RequestBody AssignPlayerRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        log.info("Assigning player playerId={} teamId={} amount={}", req.playerId(), req.teamId(), req.amount());
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(req.playerId(), loggedInUser);
        SportsAuctionPlayer player = auctionService.assignPlayer(req, loggedInUser.getId());
        return ResponseEntity.ok(auctionService.toPlayerResponse(player));
    }

    @PostMapping("/{playerId}/pass")
    public ResponseEntity<SportsAuctionPlayerResponse> passPlayer(
            @PathVariable Long playerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        log.info("Passing player playerId={}", playerId);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(playerId, loggedInUser);
        SportsAuctionPlayer player = auctionService.passPlayer(playerId, loggedInUser.getId());
        return ResponseEntity.ok(auctionService.toPlayerResponse(player));
    }

    @PostMapping("/{configId}/undo")
    public ResponseEntity<SportsAuctionUndoResponse> undoLastAction(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        return ResponseEntity.ok(auctionService.undoLastAction(configId, loggedInUser.getId()));
    }

    @GetMapping("/{configId}/history")
    public ResponseEntity<List<com.manacommunity.api.sports.dto.SportsAuctionActionResponse>> getActionHistory(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        return ResponseEntity.ok(auctionService.getActionHistory(configId));
    }

    @PostMapping("/{configId}/requeue-unsold")
    public ResponseEntity<java.util.Map<String, Object>> requeueUnsold(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        int count = auctionService.requeueUnsoldPlayers(configId, loggedInUser.getId());
        return ResponseEntity.ok(java.util.Map.of("requeuedCount", count));
    }

    @GetMapping("/{configId}/reserve-pool")
    public ResponseEntity<List<SportsAuctionPlayerResponse>> getReservePool(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        return ResponseEntity.ok(auctionService.getReservePool(configId));
    }

    @PostMapping("/{configId}/reset")
    public ResponseEntity<java.util.Map<String, Object>> resetAuction(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        return ResponseEntity.ok(auctionService.resetAuction(configId, loggedInUser.getId()));
    }

    @PostMapping("/{playerId}/withdraw")
    public ResponseEntity<SportsAuctionPlayerResponse> withdrawPlayer(
            @PathVariable Long playerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(playerId, loggedInUser);
        SportsAuctionPlayer player = auctionService.withdrawPlayer(playerId, loggedInUser.getId());
        return ResponseEntity.ok(auctionService.toPlayerResponse(player));
    }

    @GetMapping("/bids/{playerId}")
    public ResponseEntity<List<SportsAuctionBidResponse>> getBidHistory(
            @PathVariable Long playerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(playerId, loggedInUser);
        return ResponseEntity.ok(auctionService.getBidHistory(playerId).stream()
                .map(this::toBidResponse).toList());
    }

    @GetMapping("/{configId}/teams")
    public ResponseEntity<List<SportsAuctionTeamResponse>> getTeams(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        return ResponseEntity.ok(auctionService.getTeamResponses(configId, false));
    }

    @GetMapping("/{configId}/players")
    public ResponseEntity<List<SportsAuctionPlayerResponse>> getPlayers(
            @PathVariable Long configId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_LIVE_AUCTION);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        return ResponseEntity.ok(auctionService.getPlayerResponses(configId, category, status));
    }

    private SportsAuctionBidResponse toBidResponse(SportsAuctionBid b) {
        return SportsAuctionBidResponse.builder()
                .id(b.getId())
                .configId(b.getConfig() != null ? b.getConfig().getId() : null)
                .playerId(b.getPlayer() != null ? b.getPlayer().getId() : null)
                .teamId(b.getTeam() != null ? b.getTeam().getId() : null)
                .teamName(b.getTeam() != null ? b.getTeam().getTeamName() : null)
                .bidAmount(b.getBidAmount())
                .incrementUsed(b.getIncrementUsed())
                .isRtm(b.getIsRtm())
                .bidByUserId(b.getBidByUser() != null ? b.getBidByUser().getId() : null)
                .bidAt(b.getBidAt())
                .build();
    }
}
