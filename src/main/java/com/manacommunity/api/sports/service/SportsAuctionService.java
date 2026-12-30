package com.manacommunity.api.sports.service;
import com.manacommunity.api.sports.dto.PlayerWithBidResponse;
import com.manacommunity.api.sports.dto.AssignPlayerRequest;
import com.manacommunity.api.sports.dto.EditLastBidRequest;
import com.manacommunity.api.sports.dto.SoldPlayerRequest;
import com.manacommunity.api.sports.dto.UpdateSoldPlayerRequest;
import com.manacommunity.api.sports.dto.SportsAuctionConfigRequest;
import com.manacommunity.api.sports.dto.SportsAuctionConfigResponse;
import com.manacommunity.api.sports.dto.SportsAuctionPlayerRequest;
import com.manacommunity.api.sports.dto.SportsAuctionPlayerResponse;
import com.manacommunity.api.sports.dto.SportsAuctionStatsResponse;
import com.manacommunity.api.sports.dto.SportsAuctionTeamResponse;
import com.manacommunity.api.sports.dto.SportsAuctionUndoResponse;
import com.manacommunity.api.sports.dto.SportsAuctionActionResponse;


import com.manacommunity.api.dto.*;
import com.manacommunity.api.sports.model.SportsAuctionBid;
import com.manacommunity.api.sports.model.SportsAuctionConfig;
import com.manacommunity.api.sports.model.SportsAuctionPlayer;
import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.user.model.AppUser;

import java.util.List;
import java.util.Optional;

public interface SportsAuctionService {
    
    List<SportsAuctionConfig> getConfigsBySportAndCommunity(Long sportId, Long communityId);
    List<SportsAuctionConfig> getAllConfigsByCommunity(Long communityId);
    List<SportsAuctionConfig> getAllConfigs();
    SportsAuctionConfigResponse getConfigResponse(Long id);
    List<SportsAuctionConfigResponse> getConfigResponsesBySportAndCommunity(Long sportId, Long communityId);
    List<SportsAuctionConfigResponse> getConfigResponsesByCommunity(Long communityId);
    List<SportsAuctionConfigResponse> getAllConfigResponses();
    void requireCaptainCandidate(Long configId, Long userId);
    void requireConfigAccess(Long configId, AppUser user);
    void requirePlayerAccess(Long playerId, AppUser user);
    void requireTeamAccess(Long teamId, AppUser user);
    void requireEventAccess(Long eventId, AppUser user);
    SportsAuctionConfig createConfig(SportsAuctionConfigRequest req, Long adminUserId);
    SportsAuctionConfig updateConfig(Long configId, SportsAuctionConfigRequest req);
    SportsAuctionConfig updateStatus(Long configId, String status);
    
    // Live Auction actions
    SportsAuctionBid placeBid(BidRequest req, Long biddingUserId);
    SportsAuctionBid editLastBid(EditLastBidRequest req, Long adminUserId);
    PlayerWithBidResponse deleteLastBid(Long playerId, Long adminUserId);
    SportsAuctionPlayer soldPlayer(SoldPlayerRequest req, Long adminUserId);
    SportsAuctionPlayer updateSoldPlayer(UpdateSoldPlayerRequest req, Long adminUserId);
    SportsAuctionPlayer requeueSoldPlayer(Long playerId, Long adminUserId);

    /** Assigns a player to a team at an entered amount, without bidding. */
    SportsAuctionPlayer assignPlayer(AssignPlayerRequest req, Long adminUserId);
    SportsAuctionPlayer passPlayer(Long playerId, Long adminUserId);
    SportsAuctionUndoResponse undoLastAction(Long configId, Long adminUserId);
    List<SportsAuctionActionResponse> getActionHistory(Long configId);
    java.util.Map<String, Object> resetAuction(Long configId, Long adminUserId);
    SportsAuctionPlayer withdrawPlayer(Long playerId, Long adminUserId);
    int requeueUnsoldPlayers(Long configId, Long adminUserId);
    List<SportsAuctionPlayerResponse> getReservePool(Long configId);
    // History and Lists
    SportsAuctionStatsResponse getAuctionStats(Long configId);
    List<SportsAuctionTeamResponse> getTeamResponses(Long configId, boolean participatingOnly);
    SportsAuctionTeamResponse toTeamResponse(SportsAuctionTeam team);
    long getConfirmedRegistrationCount(Long configId);
    List<SportsAuctionBid> getBidHistory(Long playerId);
    List<SportsAuctionPlayer> getPlayers(Long configId, String category, String status);
    List<SportsAuctionPlayerResponse> getPlayerResponses(Long configId, String category, String status);
    SportsAuctionPlayerResponse toPlayerResponse(SportsAuctionPlayer player);

    PlayerWithBidResponse getCurrentPlayer(Long configId);
    PlayerWithBidResponse pickRandomPlayer(Long configId);
    
    SportsAuctionPlayer createPlayer(Long configId, SportsAuctionPlayerRequest req);
    void deletePlayer(Long playerId);
}
