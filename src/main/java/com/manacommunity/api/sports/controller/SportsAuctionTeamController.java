package com.manacommunity.api.sports.controller;

import com.manacommunity.api.sports.dto.SportsAuctionTeamBrandingRequest;
import com.manacommunity.api.sports.dto.SportsAuctionTeamRequest;
import com.manacommunity.api.sports.dto.SportsAuctionTeamResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.dto.SportsAuctionTeamPlayerResponse;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.sports.service.SportsAuctionService;
import com.manacommunity.api.sports.service.SportsAuctionTeamService;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.constants.permissions.SportsPermissions;
import static com.manacommunity.api.constants.PermissionConstants.*;
import static com.manacommunity.api.constants.permissions.SportsPermissions.*;
import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_PLAYER_POOL;
import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_TEAMS_DASHBOARD;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_PLAYER_POOL;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_TEAMS_DASHBOARD;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/auction/teams")
@RequiredArgsConstructor
public class SportsAuctionTeamController {

    private final SportsAuctionTeamService auctionTeamService;
    private final SportsAuctionService auctionService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;
    private final com.manacommunity.api.sports.service.SportsAuctionTeamContactService teamContactService;

    @GetMapping("/{configId}")
    public ResponseEntity<List<SportsAuctionTeamResponse>> getTeams(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_TEAMS_DASHBOARD, VIEW_PLAYER_POOL);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(configId, loggedInUser);
        return ResponseEntity.ok(auctionTeamService.getTeams(configId).stream()
                .filter(com.manacommunity.api.sports.util.AuctionCaptains::takesPartInAuction)
                .map(this::toResponse).toList());
    }

    /** Captain management: every team, including those waiting for a captain. */
    @GetMapping("/{configId}/all")
    public ResponseEntity<List<SportsAuctionTeamResponse>> getAllTeams(
            @PathVariable Long configId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_TEAMS_DASHBOARD);
        auctionService.requireConfigAccess(configId, loggedInUserService.resolve(principal));
        return ResponseEntity.ok(auctionTeamService.getAllTeams(configId).stream().map(this::toResponse).toList());
    }

    @PutMapping("/{teamId}/captain")
    public ResponseEntity<SportsAuctionTeamResponse> assignCaptain(
            @PathVariable Long teamId,
            @RequestParam Long userId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_TEAMS_DASHBOARD);
        log.info("Assigning captain userId={} to teamId={}", userId, teamId);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireTeamAccess(teamId, loggedInUser);
        auctionService.requireCaptainCandidate(auctionTeamService.getTeamConfigId(teamId), userId);
        return ResponseEntity.ok(toResponse(auctionTeamService.assignCaptain(teamId, userId)));
    }

    @DeleteMapping("/{teamId}/captain")
    public ResponseEntity<SportsAuctionTeamResponse> withdrawCaptain(
            @PathVariable Long teamId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_TEAMS_DASHBOARD);
        log.info("Withdrawing captain of teamId={}", teamId);
        auctionService.requireTeamAccess(teamId, loggedInUserService.resolve(principal));
        return ResponseEntity.ok(toResponse(auctionTeamService.withdrawCaptain(teamId)));
    }

    /** Flats and phone numbers of a squad: organisers only. */
    @GetMapping("/{teamId}/contacts")
    public ResponseEntity<List<com.manacommunity.api.sports.dto.SportsAuctionTeamContactResponse>> getTeamContacts(
            @PathVariable Long teamId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal,
                CREATE_EDIT_TEAMS_DASHBOARD, SportsPermissions.CREATE_EDIT_AUCTION_RESULTS);
        auctionService.requireTeamAccess(teamId, loggedInUserService.resolve(principal));
        return ResponseEntity.ok(teamContactService.contacts(teamId));
    }

    @GetMapping("/nominated/{eventId}")
    public ResponseEntity<List<SportsAuctionTeamResponse>> getNominatedCaptains(
            @PathVariable Long eventId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_TEAMS_DASHBOARD, VIEW_PLAYER_POOL);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireEventAccess(eventId, loggedInUser);
        return ResponseEntity.ok(auctionTeamService.getNominatedCaptains(eventId).stream().map(this::toResponse).toList());
    }

    @GetMapping("/captain/mine")
    public ResponseEntity<List<SportsAuctionTeamResponse>> getMyCaptainRegistrations(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_PLAYER_POOL);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(auctionTeamService.getCaptainRegistration(loggedInUser.getId()).stream().map(this::toResponse).toList());
    }

    @PostMapping
    public ResponseEntity<SportsAuctionTeamResponse> createTeam(
            @Valid @RequestBody SportsAuctionTeamRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_TEAMS_DASHBOARD);
        log.info("Creating auction team configId={}", req.configId());
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(req.configId(), loggedInUser);
        auctionService.requireCaptainCandidate(req.configId(), req.ownerUserId());
        SportsAuctionTeam created = auctionTeamService.createTeam(req, loggedInUser.getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{teamId}/branding")
    public ResponseEntity<SportsAuctionTeamResponse> updateBranding(
            @PathVariable Long teamId,
            @RequestBody SportsAuctionTeamBrandingRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_TEAMS_DASHBOARD, VIEW_TEAMS_DASHBOARD, VIEW_PLAYER_POOL);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireTeamAccess(teamId, loggedInUser);
        boolean isAdmin = permissionCheckService.hasAnyPermission(principal, CREATE_EDIT_TEAMS_DASHBOARD);
        SportsAuctionTeam updated = auctionTeamService.updateTeamBranding(
                teamId,
                req != null ? req.logoUrl() : null,
                req != null ? req.logoEmoji() : null,
                req != null ? req.colorHex() : null,
                loggedInUser.getId(),
                isAdmin
        );
        return ResponseEntity.ok(toResponse(updated));
    }

    @PutMapping("/{teamId}/confirm-captain")
    public ResponseEntity<SportsAuctionTeamResponse> confirmCaptain(
            @PathVariable Long teamId,
            @RequestParam boolean confirm,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_PLAYER_POOL);
        log.info("Confirming captain teamId={} confirm={}", teamId, confirm);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireTeamAccess(teamId, loggedInUser);
        boolean isAdmin = permissionCheckService.hasAnyPermission(principal, CREATE_EDIT_TEAMS_DASHBOARD);
        return ResponseEntity.ok(toResponse(auctionTeamService.confirmCaptain(teamId, confirm, loggedInUser.getId(), isAdmin)));
    }

    @PostMapping("/nominate")
    public ResponseEntity<SportsAuctionTeamResponse> nominateCaptain(
            @RequestParam Long eventId,
            @RequestParam boolean nominate,
            @RequestParam(required = false) String teamName,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, SportsPermissions.VIEW_EVENT_REGISTRATIONS, CREATE_EDIT_PLAYER_POOL, CREATE_EDIT_TEAMS_DASHBOARD);
        log.info("Nominating captain eventId={} nominate={}", eventId, nominate);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireEventAccess(eventId, loggedInUser);
        boolean isAdmin = permissionCheckService.hasAnyPermission(principal, CREATE_EDIT_PLAYER_POOL, CREATE_EDIT_TEAMS_DASHBOARD);
        return ResponseEntity.ok(toResponse(auctionTeamService.nominateCaptain(eventId, loggedInUser.getId(), isAdmin, nominate, teamName)));
    }

    @DeleteMapping("/{teamId}/leave")
    public ResponseEntity<Void> leaveTeam(
            @PathVariable Long teamId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_PLAYER_POOL);
        AppUser user = loggedInUserService.resolve(principal);
        auctionService.requireTeamAccess(teamId, user);
        auctionTeamService.leaveTeam(teamId, user.getId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{teamId}/dissolve")
    public ResponseEntity<Void> dissolveTeam(
            @PathVariable Long teamId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_TEAMS_DASHBOARD);
        AppUser user = loggedInUserService.resolve(principal);
        auctionService.requireTeamAccess(teamId, user);
        auctionTeamService.dissolveTeam(teamId, user.getId());
        return ResponseEntity.noContent().build();
    }

    private SportsAuctionTeamResponse toResponse(SportsAuctionTeam t) {
        return SportsAuctionTeamResponse.builder()
                .id(t.getId())
                .configId(t.getConfig() != null ? t.getConfig().getId() : null)
                .eventId(t.getEventId())
                .teamName(t.getTeamName())
                .ownerName(t.getOwnerName())
                .ownerUserId(t.getOwnerUser() != null ? t.getOwnerUser().getId() : null)
                .captainUserId(t.getCaptainUser() != null ? t.getCaptainUser().getId() : null)
                .colorHex(t.getColorHex())
                .logoUrl(t.getLogoUrl())
                .emoji(t.getLogoEmoji())
                .totalBudget(t.getTotalBudget())
                .remainingBudget(t.getRemainingBudget())
                .reservedBudget(t.getReservedBudget())
                .availableBudget(t.getAvailableBudget())
                .spent(t.getSpent())
                .rtmCardsRemaining(t.getRtmCardsRemaining())
                .captainNomination(t.getCaptainNomination())
                .captainConfirmation(t.getCaptainConfirmation())
                .createdAt(t.getCreatedAt())
                .players(t.getPlayers() == null ? List.of() : t.getPlayers().stream()
                        .filter(player -> player.getStatus() != SportsAuctionPlayer.PlayerStatus.WITHDRAWN)
                        .map(player -> new SportsAuctionTeamPlayerResponse(
                                player.getId(), player.getPlayerName(), player.getPlayerName(),
                                player.getPlayerRole(), player.getPlayerRole(), player.getCategory(),
                                player.getSoldPrice(), player.getStatus() != null ? player.getStatus().name() : null))
                        .toList())
                .build();
    }
}
