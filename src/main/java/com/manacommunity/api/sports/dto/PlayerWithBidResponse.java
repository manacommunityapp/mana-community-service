package com.manacommunity.api.sports.dto;

import java.time.LocalDateTime;

public record PlayerWithBidResponse(
    Long    playerId,
    String  playerName,
    String  category,
    String  playerRole,
    Integer age,
    Integer basePrice,
    String  statsJson,
    Long    currentBid,
    Long    nextBid,
    Integer nextIncrement,
    String  currentBidTeamName,
    int     queueOrder,
    String  status,
    Integer innings,
    String  bestBowling,
    String  cricHeroesId,
    String  cricHeroesUrl,
    LocalDateTime verifiedAt,
    /** Link to the player's profile picture, or null when initials should be shown. */
    String  profilePicUrl,
    /** Block and flat of the player's household, or null. */
    String  flatNumber
) {
    /** Without a picture, for callers that only deal with the bidding state. */
    public PlayerWithBidResponse(
        Long playerId, String playerName, String category, String playerRole, Integer age,
        Integer basePrice, String statsJson, Long currentBid, Long nextBid, Integer nextIncrement,
        String currentBidTeamName, int queueOrder, String status, Integer innings,
        String bestBowling, String cricHeroesId, String cricHeroesUrl, LocalDateTime verifiedAt
    ) {
        this(playerId, playerName, category, playerRole, age, basePrice, statsJson, currentBid, nextBid,
             nextIncrement, currentBidTeamName, queueOrder, status, innings, bestBowling, cricHeroesId,
             cricHeroesUrl, verifiedAt, null, null);
    }
}
