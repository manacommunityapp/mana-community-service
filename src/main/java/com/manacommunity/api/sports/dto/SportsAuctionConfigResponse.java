package com.manacommunity.api.sports.dto;

public record SportsAuctionConfigResponse(
    Long   id,
    Long   eventId,
    String eventName,
    String sportName,
    Long   sportId,
    Long   communityId,
    String seasonName,
    String auctionFormat,
    int    totalTeams,
    int    totalPlayers,
    long   budgetPerTeam,
    int    basePrice,
    int    bidIncrementDefault,
    long   bidIncrementThreshold,
    int    bidIncrementAbove,
    int    bidTimerSeconds,
    boolean rtmEnabled,
    String  unsoldRule,
    String  status,
    java.util.List<String> categories,
    java.util.List<String> committeeMembers,
    /** Players every team must have before any team may buy more; 0 means no limit. */
    int squadLimit
) {}
