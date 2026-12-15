package com.manacommunity.api.sports.controller;

import com.manacommunity.api.sports.dto.SportsAuctionPlayerRequest;
import com.manacommunity.api.sports.dto.SportsAuctionPlayerResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.sports.service.SportsAuctionPlayerService;
import com.manacommunity.api.sports.service.SportsAuctionService;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/api/auction/players")
@RequiredArgsConstructor
public class SportsAuctionPlayerController {

    private final SportsAuctionPlayerService auctionPlayerService;
    private final SportsAuctionService auctionService;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','AUCTION_ADMIN','SPORTS_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<SportsAuctionPlayerResponse> createPlayer(
            @Valid @RequestBody SportsAuctionPlayerRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        log.info("Creating auction player configId={} userId={}", req.getConfigId(), req.getUserId());
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requireConfigAccess(req.getConfigId(), loggedInUser);
        SportsAuctionPlayer saved = auctionService.createPlayer(req.getConfigId(), req);
        return ResponseEntity.status(HttpStatus.CREATED).body(auctionService.toPlayerResponse(saved));
    }

    @DeleteMapping("/{playerId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','AUCTION_ADMIN','SPORTS_ADMIN','COMMUNITY_ADMIN')")
    public ResponseEntity<Void> deletePlayer(
            @PathVariable Long playerId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        auctionService.requirePlayerAccess(playerId, loggedInUser);
        auctionService.deletePlayer(playerId);
        return ResponseEntity.noContent().build();
    }

    public static SportsAuctionPlayerResponse toResponse(SportsAuctionPlayer p) {
        return toResponse(p, com.manacommunity.api.sports.util.AuctionPlayerPhoto.urlFor(p.getUser(), p.getPlayerName()));
    }

    public static SportsAuctionPlayerResponse toResponse(SportsAuctionPlayer p, String resolvedProfilePicUrl) {
        return SportsAuctionPlayerResponse.builder()
                .id(p.getId())
                .configId(p.getConfig() != null ? p.getConfig().getId() : null)
                .userId(p.getUser() != null ? p.getUser().getId() : null)
                .playerName(p.getPlayerName())
                .category(p.getCategory())
                .playerRole(p.getPlayerRole())
                .age(p.getAge())
                .basePrice(p.getBasePrice())
                .statsJson(p.getStatsJson())
                .queueOrder(p.getQueueOrder())
                .status(p.getStatus() != null ? p.getStatus().name() : null)
                .assignedTeamId(p.getAssignedTeam() != null ? p.getAssignedTeam().getId() : null)
                .assignedTeamName(p.getAssignedTeam() != null ? p.getAssignedTeam().getTeamName() : null)
                .soldPrice(p.getSoldPrice())
                .rtmUsed(p.getRtmUsed())
                .soldAt(p.getSoldAt())
                .innings(p.getInnings())
                .bestBowling(p.getBestBowling())
                .cricHeroesId(p.getCricheroesId())
                .cricHeroesUrl(p.getCricheroesUrl())
                .verifiedAt(p.getVerifiedAt())
                .profilePicUrl(resolvedProfilePicUrl)
                .flatNumber(com.manacommunity.api.sports.util.AuctionPlayerFlat.labelFor(p.getUser()))
                .build();
    }
}
